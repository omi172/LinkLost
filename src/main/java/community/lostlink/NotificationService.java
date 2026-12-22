package community.lostlink;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationService {
  public enum Kind { MATCH, MESSAGE, CLAIM, RESOLUTION, GENERAL }
  public record Created(long member, long report) {}
  private static final int MAX_ATTEMPTS = 5;
  private final JdbcTemplate db;
  private final ObjectProvider<JavaMailSender> mail;
  private final ApplicationEventPublisher events;
  private final String mailFrom;

  public NotificationService(JdbcTemplate db, ObjectProvider<JavaMailSender> mail,
      ApplicationEventPublisher events, @Value("${lostlink.mail.from:}") String mailFrom) {
    this.db = db;
    this.mail = mail;
    this.events = events;
    this.mailFrom = mailFrom;
  }

  private Kind kindFromKey(String key) {
    if (key.startsWith("match:")) return Kind.MATCH;
    if (key.startsWith("message:")) return Kind.MESSAGE;
    if (key.startsWith("claim:") || key.startsWith("decision:")) return Kind.CLAIM;
    if (key.startsWith("resolution:")) return Kind.RESOLUTION;
    return Kind.GENERAL;
  }

  private Kind parseKind(String value) {
    try { return Kind.valueOf(value.toUpperCase(Locale.ROOT)); }
    catch (RuntimeException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid notification type"); }
  }

  private boolean emailEnabled(long member, Kind kind) {
    Boolean global = db.queryForObject("SELECT email_notifications FROM members WHERE id = ?", Boolean.class, member);
    if (!Boolean.TRUE.equals(global)) return false;
    var values = db.queryForList("SELECT email_enabled FROM notification_preferences WHERE member_id = ? AND kind = ?",
      Boolean.class, member, kind.name());
    return values.isEmpty() || Boolean.TRUE.equals(values.get(0));
  }

  public void notifyMember(long member, String key, String message, long report) {
    Kind kind = kindFromKey(key);
    String state = emailEnabled(member, kind) ? "PENDING" : "SKIPPED";
    try {
      db.update("""
        INSERT INTO notifications(member_id,event_key,message,report_id,kind,email_state)
        VALUES(?,?,?,?,?,?)
        """, member, key, message, report, kind.name(), state);
    } catch (DuplicateKeyException ignored) { return; }
    events.publishEvent(new Created(member, report));
  }

  public List<Map<String, Object>> list(long member, boolean unread, String kind, Long before, int limit) {
    String sql = """
      SELECT id AS "id", message AS "message", report_id AS "reportId", is_read AS "read",
      created_at AS "createdAt", kind AS "kind", email_state AS "emailState"
      FROM notifications WHERE member_id = ?
      """;
    var args = new ArrayList<Object>();
    args.add(member);
    if (unread) sql += " AND is_read = FALSE";
    if (kind != null && !kind.isBlank()) { sql += " AND kind = ?"; args.add(parseKind(kind).name()); }
    if (before != null) { sql += " AND id < ?"; args.add(before); }
    sql += " ORDER BY id DESC LIMIT ?";
    args.add(Math.max(1, Math.min(100, limit)));
    return db.queryForList(sql, args.toArray());
  }

  public Map<String, Object> summary(long member) {
    int unread = db.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ? AND is_read = FALSE",
      Integer.class, member);
    return Map.of("unread", unread);
  }

  public void markRead(long member, Long id) {
    if (id == null) db.update("UPDATE notifications SET is_read = TRUE WHERE member_id = ?", member);
    else if (db.update("UPDATE notifications SET is_read = TRUE WHERE member_id = ? AND id = ?", member, id) == 0)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found");
  }

  public Map<String, Object> preferences(long member) {
    var types = new LinkedHashMap<String, Boolean>();
    for (Kind kind : Kind.values()) types.put(kind.name(), true);
    for (var row : db.queryForList("SELECT kind, email_enabled FROM notification_preferences WHERE member_id = ?", member))
      types.put(row.get("kind").toString(), (Boolean) row.get("email_enabled"));
    Boolean enabled = db.queryForObject("SELECT email_notifications FROM members WHERE id = ?", Boolean.class, member);
    return Map.of("emailNotifications", enabled, "types", types,
      "mailConfigured", !mailFrom.isBlank() && mail.getIfAvailable() != null);
  }

  @Transactional
  public void savePreferences(long member, boolean enabled, Map<String, Object> types) {
    for (var entry : types.entrySet()) {
      Kind kind = parseKind(entry.getKey());
      if (!(entry.getValue() instanceof Boolean value))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Notification preferences must be boolean");
      int changed = db.update("UPDATE notification_preferences SET email_enabled = ? WHERE member_id = ? AND kind = ?",
        value, member, kind.name());
      if (changed == 0) db.update("INSERT INTO notification_preferences(member_id,kind,email_enabled) VALUES(?,?,?)",
        member, kind.name(), value);
      if (!value) db.update("""
        UPDATE notifications SET email_state = 'SKIPPED' WHERE member_id = ? AND kind = ?
        AND email_state IN ('PENDING','RETRY','FAILED')
        """, member, kind.name());
    }
    db.update("UPDATE members SET email_notifications = ? WHERE id = ?", enabled, member);
    if (!enabled) db.update("""
      UPDATE notifications SET email_state = 'SKIPPED' WHERE member_id = ?
      AND email_state IN ('PENDING','RETRY','FAILED')
      """, member);
  }

  public void retryEmail(long member, long id) {
    var rows = db.queryForList("SELECT kind FROM notifications WHERE member_id = ? AND id = ? AND email_state = 'FAILED'",
      String.class, member, id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Failed delivery not found");
    if (!emailEnabled(member, parseKind(rows.get(0))))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enable email for this notification type first");
    db.update("UPDATE notifications SET email_state = 'PENDING', email_attempts = 0, next_attempt_at = NULL WHERE member_id = ? AND id = ? AND email_state = 'FAILED'",
      member, id);
  }

  static Timestamp nextAttempt(int attempts) {
    long minutes = Math.min(60, 1L << Math.min(attempts, 6));
    return Timestamp.from(Instant.now().plus(minutes, ChronoUnit.MINUTES));
  }

  @Scheduled(initialDelay = 60000, fixedDelay = 60000)
  public void deliverEmail() {
    JavaMailSender sender = mail.getIfAvailable();
    if (sender == null || mailFrom.isBlank()) return;
    Timestamp now = Timestamp.from(Instant.now());
    var pending = db.queryForList("""
      SELECT n.id AS "id", n.email_attempts AS "attempts", n.message AS "message", m.email AS "email"
      FROM notifications n JOIN members m ON m.id = n.member_id
      LEFT JOIN notification_preferences p ON p.member_id = n.member_id AND p.kind = n.kind
      WHERE m.email_notifications = TRUE AND COALESCE(p.email_enabled, TRUE) = TRUE
      AND n.email_state IN ('PENDING','RETRY','SENDING')
      AND (n.next_attempt_at IS NULL OR n.next_attempt_at <= ?) ORDER BY n.id LIMIT 25
      """, now);
    for (var row : pending) {
      long id = ((Number) row.get("id")).longValue();
      int attempts = ((Number) row.get("attempts")).intValue() + 1;
      Timestamp lease = Timestamp.from(Instant.now().plus(5, ChronoUnit.MINUTES));
      int claimed = db.update("""
        UPDATE notifications SET email_state = 'SENDING', email_attempts = email_attempts + 1, next_attempt_at = ?
        WHERE id = ? AND email_state IN ('PENDING','RETRY','SENDING')
        AND (next_attempt_at IS NULL OR next_attempt_at <= ?)
        """, lease, id, now);
      if (claimed == 0) continue;
      try {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(row.get("email").toString());
        message.setSubject("LostLink notification");
        message.setText(row.get("message").toString());
        sender.send(message);
        db.update("UPDATE notifications SET email_state = 'SENT', email_sent = TRUE, delivered_at = ?, next_attempt_at = NULL WHERE id = ?",
          Timestamp.from(Instant.now()), id);
      } catch (RuntimeException error) {
        db.update("UPDATE notifications SET email_state = ?, next_attempt_at = ? WHERE id = ?",
          attempts >= MAX_ATTEMPTS ? "FAILED" : "RETRY", attempts >= MAX_ATTEMPTS ? null : nextAttempt(attempts), id);
      }
    }
  }
}
