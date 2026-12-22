package community.lostlink;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class CommunityFeatures {
  private final JdbcTemplate db;
  private final ObjectProvider<JavaMailSender> mail;
  private final String mailFrom;
  private final Map<Long, CopyOnWriteArrayList<SseEmitter>> listeners = new ConcurrentHashMap<>();

  public CommunityFeatures(JdbcTemplate db, ObjectProvider<JavaMailSender> mail,
      @Value("${lostlink.mail.from:}") String mailFrom) {
    this.db = db;
    this.mail = mail;
    this.mailFrom = mailFrom;
  }

  public static Double coordinate(Object value, double limit) {
    if (value == null || value.toString().isBlank()) return null;
    try {
      double number = Double.parseDouble(value.toString());
      if (Double.isFinite(number) && Math.abs(number) <= limit) return number;
    } catch (NumberFormatException ignored) { }
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid map coordinates");
  }

  public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
    double a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2)
      + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
      * Math.pow(Math.sin(Math.toRadians(lon2 - lon1) / 2), 2);
    return 6371 * 2 * Math.asin(Math.sqrt(Math.min(1, a)));
  }

  private static Set<String> words(Object text) {
    return new java.util.HashSet<>(List.of(String.valueOf(text).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")));
  }

  public static int matchScore(Map<String, Object> a, Map<String, Object> b) {
    if (a.get("kind").equals(b.get("kind")) || a.get("id").equals(b.get("id"))) return 0;
    int score = a.get("category").equals(b.get("category")) ? 40 : 0;
    long days = Math.abs(ChronoUnit.DAYS.between(
      LocalDate.parse(a.get("date").toString().substring(0, 10)),
      LocalDate.parse(b.get("date").toString().substring(0, 10))));
    if (days <= 7) score += 20;
    else if (days <= 30) score += 10;
    Set<String> first = words(a.get("title") + " " + a.get("description"));
    Set<String> second = words(b.get("title") + " " + b.get("description"));
    first.retainAll(second);
    first.removeIf(word -> word.length() < 3);
    score += Math.min(20, first.size() * 5);
    if (a.get("latitude") instanceof Number lat1 && a.get("longitude") instanceof Number lon1
        && b.get("latitude") instanceof Number lat2 && b.get("longitude") instanceof Number lon2) {
      double km = distanceKm(lat1.doubleValue(), lon1.doubleValue(), lat2.doubleValue(), lon2.doubleValue());
      score += km <= 5 ? 20 : km <= 25 ? 10 : 0;
    } else {
      Set<String> places = words(a.get("location"));
      places.retainAll(words(b.get("location")));
      places.removeIf(word -> word.length() < 3);
      if (!places.isEmpty()) score += 15;
    }
    return score;
  }

  public SseEmitter subscribe(long member) {
    SseEmitter emitter = new SseEmitter(180000L);
    listeners.computeIfAbsent(member, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
    Runnable remove = () -> {
      var list = listeners.get(member);
      if (list != null) {
        list.remove(emitter);
        if (list.isEmpty()) listeners.remove(member, list);
      }
    };
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError(error -> remove.run());
    try { emitter.send(SseEmitter.event().name("ready").data("connected")); }
    catch (Exception error) { remove.run(); }
    return emitter;
  }

  public void publish(long member, String event, long report) {
    var list = listeners.get(member);
    if (list == null) return;
    for (SseEmitter emitter : list) {
      try { emitter.send(SseEmitter.event().name(event).data(report)); }
      catch (Exception error) { list.remove(emitter); }
    }
  }

  public void notifyMember(long member, String key, String message, long report) {
    try {
      db.update("INSERT INTO notifications(member_id,event_key,message,report_id) VALUES(?,?,?,?)",
        member, key, message, report);
      publish(member, "notification", report);
    } catch (DuplicateKeyException ignored) { }
  }

  @Scheduled(initialDelay = 30000, fixedDelay = 300000)
  public void archiveAndMatch() {
    db.update("UPDATE reports SET archived = TRUE WHERE archived = FALSE AND resolved = FALSE AND created_at < ?",
      Timestamp.from(Instant.now().minus(90, ChronoUnit.DAYS)));
    List<Map<String, Object>> reports = db.queryForList("""
      SELECT id AS "id", owner_id AS "ownerId", kind AS "kind", category AS "category",
      title AS "title", description AS "description", location_text AS "location",
      item_date AS "date", latitude AS "latitude", longitude AS "longitude"
      FROM reports WHERE resolved = FALSE AND archived = FALSE ORDER BY created_at DESC LIMIT 500
      """);
    for (int i = 0; i < reports.size(); i++) {
      var a = reports.get(i);
      for (int j = i + 1; j < reports.size(); j++) {
        var b = reports.get(j);
        if (!a.get("category").equals(b.get("category")) || a.get("ownerId").equals(b.get("ownerId"))
            || matchScore(a, b) < 70) continue;
        long aid = ((Number) a.get("id")).longValue();
        long bid = ((Number) b.get("id")).longValue();
        notifyMember(((Number) a.get("ownerId")).longValue(), "match:" + aid + ":" + bid,
          "Possible match for " + a.get("title"), bid);
        notifyMember(((Number) b.get("ownerId")).longValue(), "match:" + bid + ":" + aid,
          "Possible match for " + b.get("title"), aid);
      }
    }
  }

  @Scheduled(initialDelay = 60000, fixedDelay = 60000)
  public void deliverEmail() {
    JavaMailSender sender = mail.getIfAvailable();
    if (sender == null || mailFrom.isBlank()) return;
    var pending = db.queryForList("""
      SELECT n.id AS "id", n.message AS "message", m.email AS "email"
      FROM notifications n JOIN members m ON m.id = n.member_id
      WHERE n.email_sent = FALSE AND m.email_notifications = TRUE ORDER BY n.id LIMIT 25
      """);
    for (var row : pending) {
      try {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(row.get("email").toString());
        message.setSubject("LostLink notification");
        message.setText(row.get("message").toString());
        sender.send(message);
        db.update("UPDATE notifications SET email_sent = TRUE WHERE id = ?", row.get("id"));
      } catch (RuntimeException ignored) {
        // Leave the notification pending for the next delivery attempt.
      }
    }
  }
}
