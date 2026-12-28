package community.lostlink;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class CommunityController {
  private final JdbcTemplate db;
  private final CommunityFeatures features;
  private final NearbyAlerts nearby;
  private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
  private static final List<String> CATEGORIES = List.of("Accessories", "Electronics", "Bags", "Documents", "Clothing", "Other");
  private static final String REPORTS = """
    SELECT r.id AS "id", r.owner_id AS "ownerId", m.display_name AS "reporter",
      EXISTS(SELECT 1 FROM pickup_requests p WHERE p.recipient_id = m.id AND p.status = 'COMPLETED') AS "verifiedUser",
      r.title AS "title", r.kind AS "kind", r.category AS "category",
      r.location_text AS "location", r.item_date AS "date", r.description AS "description",
      r.image_path AS "image", r.resolved AS "resolved", r.created_at AS "createdAt",
      r.latitude AS "latitude", r.longitude AS "longitude", r.archived AS "archived"
    FROM reports r JOIN members m ON m.id = r.owner_id
    """;

  public CommunityController(JdbcTemplate db, CommunityFeatures features, NearbyAlerts nearby) {
    this.db = db;
    this.features = features;
    this.nearby = nearby;
  }

  private ResponseStatusException error(HttpStatus status, String message) {
    return new ResponseStatusException(status, message);
  }

  private String required(Map<String, Object> body, String key, int max) {
    String value = String.valueOf(body.getOrDefault(key, "")).trim();
    if (value.isEmpty() || value.length() > max) throw error(HttpStatus.BAD_REQUEST, "Invalid " + key);
    return value;
  }

  private Long current(HttpSession session) {
    return (Long) session.getAttribute("memberId");
  }

  private long member(HttpSession session) {
    Long id = current(session);
    if (id == null) throw error(HttpStatus.UNAUTHORIZED, "Please sign in first");
    return id;
  }

  private Map<String, Object> profile(long id) {
    return db.queryForMap("""
      SELECT m.id AS "id", m.display_name AS "name", m.email AS "email",
      m.reputation_points AS "reputationPoints",
      EXISTS(SELECT 1 FROM pickup_requests p WHERE p.recipient_id = m.id AND p.status = 'COMPLETED') AS "verifiedUser"
      FROM members m WHERE m.id = ?
      """, id);
  }

  @GetMapping("/me")
  public Object me(HttpSession session) {
    Long id = current(session);
    return id == null ? Map.of("user", false) : Map.of("user", profile(id));
  }

  @PostMapping("/register")
  public Object register(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    String name = required(body, "name", 80);
    String email = required(body, "email", 180).toLowerCase();
    String password = required(body, "password", 72);
    if (!Pattern.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+", email) || password.length() < 8)
      throw error(HttpStatus.BAD_REQUEST, "Use a valid email and a password of at least 8 characters");
    if (db.queryForObject("SELECT COUNT(*) FROM members WHERE email = ?", Integer.class, email) > 0)
      throw error(HttpStatus.CONFLICT, "This email is already registered");
    db.update("INSERT INTO members(display_name, email, password_hash) VALUES(?,?,?)", name, email, passwords.encode(password));
    return signIn(email, request);
  }

  private Object signIn(String email, HttpServletRequest request) {
    long id = db.queryForObject("SELECT id FROM members WHERE email = ?", Long.class, email);
    HttpSession old = request.getSession(false);
    if (old != null) old.invalidate();
    request.getSession(true).setAttribute("memberId", id);
    return Map.of("user", profile(id));
  }

  @PostMapping("/login")
  public Object login(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    String email = required(body, "email", 180).toLowerCase();
    String password = required(body, "password", 72);
    List<String> hashes = db.queryForList("SELECT password_hash FROM members WHERE email = ?", String.class, email);
    if (hashes.isEmpty() || !passwords.matches(password, hashes.get(0)))
      throw error(HttpStatus.UNAUTHORIZED, "Incorrect email or password");
    return signIn(email, request);
  }

  @PostMapping("/logout")
  public Object logout(HttpSession session) {
    session.invalidate();
    return Map.of("ok", true);
  }

  @GetMapping("/reports")
  public Object reports(@RequestParam(defaultValue = "all") String kind,
      @RequestParam(defaultValue = "all") String category,
      @RequestParam(defaultValue = "all") String scope,
      @RequestParam(defaultValue = "newest") String sort, HttpSession session) {
    String sql = REPORTS + " WHERE 1=1";
    java.util.ArrayList<Object> args = new java.util.ArrayList<>();
    if (!scope.equals("mine")) sql += " AND r.archived = FALSE";
    if (!kind.equals("all")) {
      if (!List.of("LOST", "FOUND", "RESOLVED").contains(kind)) throw error(HttpStatus.BAD_REQUEST, "Invalid status");
      if (kind.equals("RESOLVED")) sql += " AND r.resolved = TRUE";
      else { sql += " AND r.kind = ? AND r.resolved = FALSE"; args.add(kind); }
    }
    if (!category.equals("all")) { sql += " AND r.category = ?"; args.add(category); }
    if (scope.equals("mine")) { sql += " AND r.owner_id = ?"; args.add(member(session)); }
    if (scope.equals("saved")) { sql += " AND r.id IN (SELECT report_id FROM saved_items WHERE member_id = ?)"; args.add(member(session)); }
    sql += sort.equals("oldest") ? " ORDER BY r.created_at ASC, r.id ASC" :
      sort.equals("date") ? " ORDER BY r.item_date DESC, r.id DESC" : " ORDER BY r.created_at DESC, r.id DESC";
    return db.queryForList(sql, args.toArray());
  }

  @GetMapping("/saved")
  public Object saved(HttpSession session) {
    return current(session) == null ? List.of() :
      db.queryForList("SELECT report_id FROM saved_items WHERE member_id = ?", Long.class, current(session));
  }

  @PostMapping("/reports")
  public Object create(@RequestBody Map<String, Object> body, HttpSession session) {
    long owner = member(session);
    String title = required(body, "title", 120);
    String kind = required(body, "kind", 10);
    String category = required(body, "category", 40);
    String location = required(body, "location", 150);
    String description = required(body, "description", 2000);
    if (!List.of("LOST", "FOUND").contains(kind) || !CATEGORIES.contains(category))
      throw error(HttpStatus.BAD_REQUEST, "Invalid report type or category");
    LocalDate date;
    try { date = LocalDate.parse(required(body, "date", 10)); }
    catch (RuntimeException e) { throw error(HttpStatus.BAD_REQUEST, "Invalid date"); }
    if (date.isAfter(LocalDate.now())) throw error(HttpStatus.BAD_REQUEST, "Date cannot be in the future");
    String image = String.valueOf(body.getOrDefault("image", ""));
    if (!image.isEmpty() && (image.length() > 7000000 ||
        !image.matches("data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/=]+")))
      throw error(HttpStatus.BAD_REQUEST, "Use a PNG, JPEG or WebP photo under 5 MB");
    Double latitude = CommunityFeatures.coordinate(body.get("latitude"), 90);
    Double longitude = CommunityFeatures.coordinate(body.get("longitude"), 180);
    if ((latitude == null) != (longitude == null)) throw error(HttpStatus.BAD_REQUEST, "Choose both map coordinates");
    var keys = new GeneratedKeyHolder();
    db.update(connection -> {
      var statement = connection.prepareStatement(
        "INSERT INTO reports(owner_id,title,kind,category,location_text,item_date,description,image_path,latitude,longitude) VALUES(?,?,?,?,?,?,?,?,?,?)",
        new String[] { "id" });
      Object[] values = { owner, title, kind, category, location, date, description, image, latitude, longitude };
      for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
      return statement;
    }, keys);
    if (keys.getKey() != null)
      nearby.notifyReport(keys.getKey().longValue(), owner, title, kind, category, latitude, longitude);
    return Map.of("ok", true);
  }

  private Map<String, Object> report(long id) {
    List<Map<String, Object>> rows = db.queryForList(REPORTS + " WHERE r.id = ?", id);
    if (rows.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Report not found");
    return rows.get(0);
  }

  @PostMapping("/reports/{id}/resolve")
  public Object resolve(@PathVariable long id, HttpSession session) {
    long user = member(session);
    Map<String, Object> item = report(id);
    if (((Number) item.get("ownerId")).longValue() != user) throw error(HttpStatus.FORBIDDEN, "Only the reporter can resolve this item");
    int changed = db.update("UPDATE reports SET resolved = TRUE WHERE id = ? AND resolved = FALSE", id);
    if (changed > 0 && "FOUND".equals(item.get("kind")))
      db.update("UPDATE members SET reputation_points = reputation_points + 5 WHERE id = ?", user);
    for (Long recipient : db.queryForList("""
        SELECT member_id FROM saved_items WHERE report_id = ?
        UNION SELECT claimant_id FROM claims WHERE report_id = ?
        """, Long.class, id, id)) {
      if (recipient != user) features.notifyMember(recipient, "resolution:" + id + ":" + recipient,
        "A report you followed was marked resolved", id);
    }
    return Map.of("ok", true);
  }

  @PostMapping("/reports/{id}/save")
  public Object save(@PathVariable long id, HttpSession session) {
    long user = member(session);
    report(id);
    int removed = db.update("DELETE FROM saved_items WHERE member_id = ? AND report_id = ?", user, id);
    if (removed == 0) db.update("INSERT INTO saved_items(member_id, report_id) VALUES(?,?)", user, id);
    return Map.of("saved", removed == 0);
  }

  @GetMapping("/conversations")
  public Object conversations(HttpSession session) {
    long user = member(session);
    return db.queryForList("""
      SELECT DISTINCT r.id AS "reportId", r.title AS "title", m.id AS "peerId", m.display_name AS "peer"
      FROM messages x JOIN reports r ON r.id = x.report_id
      JOIN members m ON m.id = CASE WHEN x.sender_id = ? THEN x.reader_id ELSE x.sender_id END
      WHERE x.sender_id = ? OR x.reader_id = ?
      """, user, user, user);
  }

  private void checkPeer(long reportId, long peer, long user) {
    long owner = ((Number) report(reportId).get("ownerId")).longValue();
    if (peer == user || (owner != user && owner != peer) ||
        db.queryForObject("SELECT COUNT(*) FROM members WHERE id = ?", Integer.class, peer) == 0)
      throw error(HttpStatus.FORBIDDEN, "Invalid conversation");
    if (owner == user && db.queryForObject("""
      SELECT COUNT(*) FROM messages WHERE report_id = ? AND (sender_id = ? OR reader_id = ?)
      AND (sender_id = ? OR reader_id = ?)
      """, Integer.class, reportId, peer, peer, user, user) == 0)
      throw error(HttpStatus.FORBIDDEN, "Conversation does not exist");
  }

  @GetMapping("/reports/{id}/messages/{peer}")
  public Object messages(@PathVariable long id, @PathVariable long peer, HttpSession session) {
    long user = member(session);
    checkPeer(id, peer, user);
    return db.queryForList("""
      SELECT sender_id AS "senderId", body_text AS "body", sent_at AS "sentAt" FROM messages
      WHERE report_id = ? AND ((sender_id = ? AND reader_id = ?) OR (sender_id = ? AND reader_id = ?))
      ORDER BY id
      """, id, user, peer, peer, user);
  }

  @PostMapping("/reports/{id}/messages/{peer}")
  public Object send(@PathVariable long id, @PathVariable long peer, @RequestBody Map<String, Object> body, HttpSession session) {
    long user = member(session);
    checkPeer(id, peer, user);
    String message = required(body, "message", 2000);
    db.update("INSERT INTO messages(report_id,sender_id,reader_id,body_text) VALUES(?,?,?,?)", id, user, peer, message);
    features.notifyMember(peer, "message:" + java.util.UUID.randomUUID(), "New message about a report", id);
    features.publish(peer, "chat", id);
    features.publish(user, "chat", id);
    return Map.of("ok", true);
  }
}

