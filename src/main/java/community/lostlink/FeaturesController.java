package community.lostlink;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

  @org.springframework.scheduling.annotation.Scheduled(initialDelay = 45000, fixedDelay = 60000)
  public void sendPickupReminders() {
    remind("DAY_BEFORE", Timestamp.from(Instant.now().plus(23, ChronoUnit.HOURS)),
      Timestamp.from(Instant.now().plus(24, ChronoUnit.HOURS)));
    remind("HOUR_BEFORE", Timestamp.from(Instant.now().plus(55, ChronoUnit.MINUTES)),
      Timestamp.from(Instant.now().plus(65, ChronoUnit.MINUTES)));
  }

  private void remind(String type, Timestamp start, Timestamp end) {
    var rows = db.queryForList("""
      SELECT p.id, p.report_id AS "reportId", p.requester_id AS "requester",
      p.recipient_id AS "recipient", p.pickup_at AS "pickupAt", p.pickup_location AS "location",
      r.title AS "title"
      FROM pickup_requests p JOIN reports r ON r.id = p.report_id
      WHERE p.status = 'ACCEPTED' AND p.pickup_at > ? AND p.pickup_at <= ?
      AND NOT EXISTS (SELECT 1 FROM pickup_reminders x WHERE x.pickup_id = p.id AND x.reminder_type = ?)
      """, start, end, type);
    for (var row : rows) {
      long id = ((Number) row.get("id")).longValue();
      int claimed = db.update("""
        INSERT INTO pickup_reminders(pickup_id,reminder_type) VALUES(?,?)
        """, id, type);
      if (claimed == 0) continue;
      long reportId = ((Number) row.get("reportId")).longValue();
      String when = ((Timestamp) row.get("pickupAt")).toLocalDateTime().toString().replace('T', ' ');
      String message = "Pickup reminder for " + row.get("title") + " at " + when + " · " + row.get("location");
      notifications.notifyMember(((Number) row.get("requester")).longValue(),
        "pickup-reminder:" + id + ":" + type + ":requester", message, reportId);
      notifications.notifyMember(((Number) row.get("recipient")).longValue(),
        "pickup-reminder:" + id + ":" + type + ":recipient", message, reportId);
    }
  }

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

  @GetMapping("/pickups")
  public Object pickups(HttpSession session) {
    long user = member(session);
    return db.queryForList("""
      SELECT p.id AS "id", p.report_id AS "reportId", r.title AS "title",
      p.requester_id AS "requesterId", p.recipient_id AS "recipientId",
      a.display_name AS "requester", b.display_name AS "recipient",
      p.pickup_at AS "pickupAt", p.pickup_location AS "location",
      p.note AS "note", p.status AS "status"
      FROM pickup_requests p JOIN reports r ON r.id = p.report_id
      JOIN members a ON a.id = p.requester_id JOIN members b ON b.id = p.recipient_id
      WHERE p.requester_id = ? OR p.recipient_id = ? ORDER BY p.pickup_at DESC
      """, user, user);
  }

  @PostMapping("/reports/{id}/pickups")
  public Object requestPickup(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    var rows = db.queryForList("SELECT owner_id, resolved, title FROM reports WHERE id = ?", id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not found");
    var report = rows.get(0);
    long owner = ((Number) report.get("owner_id")).longValue();
    if (owner == user) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose another member's report");
    if (Boolean.TRUE.equals(report.get("resolved"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "This report is already resolved");
    LocalDateTime at;
    try { at = LocalDateTime.parse(text(body, "pickupAt", 30)); }
    catch (RuntimeException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid pickup time"); }
    if (at.isBefore(LocalDateTime.now().plusMinutes(5)) || at.isAfter(LocalDateTime.now().plusDays(30)))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pickup time must be within the next 30 days");
    String location = text(body, "location", 180);
    String note = String.valueOf(body.getOrDefault("note", "")).trim();
    if (note.length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Note is too long");
    Long duplicate = db.query("SELECT id FROM pickup_requests WHERE report_id = ? AND requester_id = ? AND status IN ('PENDING','ACCEPTED')",
      rs -> rs.next() ? rs.getLong(1) : null, id, user);
    if (duplicate != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have an active pickup request");
    db.update("INSERT INTO pickup_requests(report_id,requester_id,recipient_id,pickup_at,pickup_location,note) VALUES(?,?,?,?,?,?)",
      id, user, owner, java.sql.Timestamp.valueOf(at), location, note);
    long pickup = db.queryForObject("SELECT MAX(id) FROM pickup_requests WHERE report_id = ? AND requester_id = ?", Long.class, id, user);
    notifications.notifyMember(owner, "pickup:" + pickup, "Pickup time proposed for " + report.get("title"), id);
    return Map.of("ok", true, "id", pickup);
  }

  @PostMapping("/pickups/{id}/decision")
  public Object pickupDecision(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    String status = text(body, "status", 20).toUpperCase(java.util.Locale.ROOT);
    if (!List.of("ACCEPTED", "DECLINED", "COMPLETED", "CANCELLED").contains(status))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pickup status");
    var rows = db.queryForList("SELECT requester_id, recipient_id, status, report_id FROM pickup_requests WHERE id = ?", id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pickup request not found");
    var row = rows.get(0);
    long requester = ((Number) row.get("requester_id")).longValue();
    long recipient = ((Number) row.get("recipient_id")).longValue();
    long report = ((Number) row.get("report_id")).longValue();
    String current = row.get("status").toString();
    boolean allowed = (List.of("ACCEPTED", "DECLINED").contains(status) && user == recipient && current.equals("PENDING"))
      || (status.equals("COMPLETED") && (user == requester || user == recipient) && current.equals("ACCEPTED"))
      || (status.equals("CANCELLED") && user == requester && List.of("PENDING", "ACCEPTED").contains(current));
    if (!allowed) throw new ResponseStatusException(HttpStatus.CONFLICT, "This pickup action is not available");
    db.update("UPDATE pickup_requests SET status = ? WHERE id = ?", status, id);
    long notify = user == requester ? recipient : requester;
    notifications.notifyMember(notify, "pickup-status:" + id + ":" + status,
      "Pickup request status changed to " + status.toLowerCase(java.util.Locale.ROOT), report);
    return Map.of("ok", true, "status", status);
  }

  private Map<String, Object> pickupForMember(long pickup, long member) {
    var rows = db.queryForList("""
      SELECT id, requester_id, recipient_id, status FROM pickup_requests
      WHERE id = ? AND (requester_id = ? OR recipient_id = ?)
      """, pickup, member, member);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pickup not found");
    return rows.get(0);
  }

  @PostMapping("/pickups/{id}/location")
  public Object updatePickupLocation(@PathVariable long id, @RequestBody Map<String, Object> body, HttpSession session) {
    long member = member(session);
    var pickup = pickupForMember(id, member);
    if (!"ACCEPTED".equals(pickup.get("status")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Location sharing is available for accepted pickups");
    Double latitude = CommunityFeatures.coordinate(body.get("latitude"), 90);
    Double longitude = CommunityFeatures.coordinate(body.get("longitude"), 180);
    if (latitude == null || longitude == null)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location coordinates are required");
    var expiry = Timestamp.from(Instant.now().plus(30, ChronoUnit.MINUTES));
    int changed = db.update("""
      UPDATE pickup_live_locations SET latitude = ?, longitude = ?, updated_at = ?, expires_at = ?
      WHERE pickup_id = ? AND member_id = ?
      """, latitude, longitude, Timestamp.from(Instant.now()), expiry, id, member);
    if (changed == 0) db.update("""
      INSERT INTO pickup_live_locations(pickup_id,member_id,latitude,longitude,updated_at,expires_at)
      VALUES(?,?,?,?,?,?)
      """, id, member, latitude, longitude, Timestamp.from(Instant.now()), expiry);
    return Map.of("ok", true, "expiresAt", expiry.toInstant().toString());
  }

  @PostMapping("/pickups/{id}/location/stop")
  public Object stopPickupLocation(@PathVariable long id, HttpSession session) {
    long member = member(session);
    pickupForMember(id, member);
    db.update("DELETE FROM pickup_live_locations WHERE pickup_id = ? AND member_id = ?", id, member);
    return Map.of("ok", true);
  }

  @GetMapping("/pickups/{id}/location")
  public Object pickupLocation(@PathVariable long id, HttpSession session) {
    long member = member(session);
    var pickup = pickupForMember(id, member);
    if (!"ACCEPTED".equals(pickup.get("status"))) return Map.of("sharing", false);
    long other = ((Number) pickup.get("requester_id")).longValue() == member
      ? ((Number) pickup.get("recipient_id")).longValue() : ((Number) pickup.get("requester_id")).longValue();
    var rows = db.queryForList("""
      SELECT latitude AS "latitude", longitude AS "longitude", updated_at AS "updatedAt", expires_at AS "expiresAt"
      FROM pickup_live_locations WHERE pickup_id = ? AND member_id = ? AND expires_at > ?
      """, id, other, Timestamp.from(Instant.now()));
    return rows.isEmpty() ? Map.of("sharing", false) : Map.of("sharing", true, "location", rows.get(0));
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
