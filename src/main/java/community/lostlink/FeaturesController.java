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

  public FeaturesController(JdbcTemplate db, CommunityFeatures features) {
    this.db = db;
    this.features = features;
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
  public Object notifications(HttpSession session) {
    return db.queryForList("""
      SELECT id AS "id", message AS "message", report_id AS "reportId", is_read AS "read",
      created_at AS "createdAt" FROM notifications WHERE member_id = ? ORDER BY id DESC LIMIT 100
      """, member(session));
  }

  @PostMapping("/notifications/read")
  public Object readNotifications(HttpSession session) {
    db.update("UPDATE notifications SET is_read = TRUE WHERE member_id = ?", member(session));
    return Map.of("ok", true);
  }

  @GetMapping("/preferences")
  public Object preferences(HttpSession session) {
    return Map.of("emailNotifications", db.queryForObject(
      "SELECT email_notifications FROM members WHERE id = ?", Boolean.class, member(session)));
  }

  @PostMapping("/preferences")
  public Object preferences(@RequestBody Map<String, Object> body, HttpSession session) {
    boolean enabled = Boolean.TRUE.equals(body.get("emailNotifications"));
    long user = member(session);
    if (enabled) db.update("UPDATE notifications SET email_sent = TRUE WHERE member_id = ?", user);
    db.update("UPDATE members SET email_notifications = ? WHERE id = ?", enabled, user);
    return Map.of("emailNotifications", enabled);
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
    db.update("UPDATE claims SET status = ? WHERE id = ?", decision, id);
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
