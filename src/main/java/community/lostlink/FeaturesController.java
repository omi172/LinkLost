package community.lostlink;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class FeaturesController {
  private final JdbcTemplate db;
  private final CommunityFeatures features;
  private final NotificationService notifications;

  public FeaturesController(JdbcTemplate db, CommunityFeatures features, NotificationService notifications) {
    this.db = db;
    this.features = features;
    this.notifications = notifications;
  }

  private long member(HttpSession session) {
    Object id = session.getAttribute("memberId");
    if (!(id instanceof Number)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in first");
    return ((Number) id).longValue();
  }

  private long owner(long report) {
    List<Long> owners = db.queryForList("SELECT owner_id FROM reports WHERE id = ?", Long.class, report);
    if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not found");
    return owners.get(0);
  }

  private String text(Map<String, Object> body, String key, int limit) {
    String value = String.valueOf(body.getOrDefault(key, "")).trim();
    if (value.isEmpty() || value.length() > limit)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + key);
    return value;
  }

  @GetMapping("/events")
  public SseEmitter events(HttpSession session) {
    return features.subscribe(member(session));
  }

  @GetMapping("/stats")
  public Object stats() {
    return db.queryForMap("""
      SELECT COUNT(*) AS "total",
      COALESCE(SUM(CASE WHEN kind = 'LOST' AND resolved = FALSE AND archived = FALSE THEN 1 ELSE 0 END), 0) AS "lost",
      COALESCE(SUM(CASE WHEN kind = 'FOUND' AND resolved = FALSE AND archived = FALSE THEN 1 ELSE 0 END), 0) AS "found",
      COALESCE(SUM(CASE WHEN resolved = TRUE THEN 1 ELSE 0 END), 0) AS "resolved" FROM reports
      """);
  }

  @GetMapping("/notifications")
  public Object notifications(@RequestParam(defaultValue = "false") boolean unread,
      @RequestParam(required = false) String kind, @RequestParam(required = false) Long before,
      @RequestParam(defaultValue = "30") int limit, HttpSession session) {
    return notifications.list(member(session), unread, kind, before, limit);
  }

  @GetMapping("/notifications/summary")
  public Object notificationSummary(HttpSession session) {
    return notifications.summary(member(session));
  }

  @PostMapping("/notifications/read")
  public Object readNotifications(HttpSession session) {
    notifications.markRead(member(session), null);
    return Map.of("ok", true);
  }

  @PostMapping("/notifications/{id}/read")
  public Object readNotification(@PathVariable long id, HttpSession session) {
    notifications.markRead(member(session), id);
    return Map.of("ok", true);
  }

  @PostMapping("/notifications/{id}/retry-email")
  public Object retryEmail(@PathVariable long id, HttpSession session) {
    notifications.retryEmail(member(session), id);
    return Map.of("ok", true);
  }

  @GetMapping("/preferences")
  public Object preferences(HttpSession session) {
    return notifications.preferences(member(session));
  }

  @PostMapping("/preferences")
  public Object preferences(@RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    if (!(body.get("emailNotifications") instanceof Boolean enabled))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email preference must be boolean");
    Map<String, Object> types = new java.util.LinkedHashMap<>();
    if (body.containsKey("types")) {
      if (!(body.get("types") instanceof Map<?, ?> values))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid notification types");
      values.forEach((key, value) -> types.put(String.valueOf(key), value));
    }
    notifications.savePreferences(user, enabled, types);
    return notifications.preferences(user);
  }

  @PostMapping("/reports/{id}/claims")
  public Object claim(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    long reporter = owner(id);
    if (user == reporter) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This is your report");
    String proof = text(body, "proof", 2000);
    try {
      db.update("INSERT INTO claims(report_id,claimant_id,proof) VALUES(?,?,?)", id, user, proof);
    } catch (DuplicateKeyException error) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "You already submitted a claim");
    }
    features.notifyMember(reporter, "claim:" + id + ":" + user, "A new ownership claim was submitted", id);
    return Map.of("ok", true);
  }

  @GetMapping("/claims")
  public Object claims(HttpSession session) {
    long user = member(session);
    return db.queryForList("""
      SELECT c.id AS "id", c.report_id AS "reportId", r.title AS "title", c.proof AS "proof",
      c.status AS "status", m.display_name AS "claimant", r.owner_id AS "ownerId"
      FROM claims c JOIN reports r ON r.id = c.report_id JOIN members m ON m.id = c.claimant_id
      WHERE r.owner_id = ? OR c.claimant_id = ? ORDER BY c.id DESC
      """, user, user);
  }

  @PostMapping("/claims/{id}/decision")
  public Object decision(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    String decision = text(body, "status", 20);
    if (!List.of("ACCEPTED", "DECLINED").contains(decision))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid decision");
    var rows = db.queryForList("""
      SELECT c.report_id AS "reportId", c.claimant_id AS "claimant", r.owner_id AS "owner"
      FROM claims c JOIN reports r ON r.id = c.report_id WHERE c.id = ? AND c.status = 'PENDING'
      """, id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending claim not found");
    var row = rows.get(0);
    if (((Number) row.get("owner")).longValue() != user)
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the reporter can decide");
    int changed = db.update("UPDATE claims SET status = ? WHERE id = ? AND status = 'PENDING'", decision, id);
    if (changed == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Claim was already decided");
    if ("ACCEPTED".equals(decision))
      db.update("UPDATE members SET reputation_points = reputation_points + 10 WHERE id = ?",
        ((Number) row.get("claimant")).longValue());
    features.notifyMember(((Number) row.get("claimant")).longValue(), "decision:" + id,
      "Your claim was " + decision.toLowerCase(), ((Number) row.get("reportId")).longValue());
    return Map.of("ok", true);
  }

  @PostMapping("/reports/{id}/flag")
  public Object flag(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    owner(id);
    try {
      db.update("INSERT INTO report_flags(report_id,member_id,reason) VALUES(?,?,?)",
        id, user, text(body, "reason", 500));
    } catch (DuplicateKeyException error) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "You already flagged this report");
    }
    return Map.of("ok", true);
  }
}
