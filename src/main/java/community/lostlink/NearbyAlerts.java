package community.lostlink;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/nearby-alerts")
public class NearbyAlerts {
  private static final List<String> CATEGORIES = List.of("All", "Accessories", "Electronics", "Bags", "Documents", "Clothing", "Other");
  private final JdbcTemplate db;
  private final CommunityFeatures features;

  public NearbyAlerts(JdbcTemplate db, CommunityFeatures features) {
    this.db = db;
    this.features = features;
  }

  private long member(HttpSession session) {
    if (!(session.getAttribute("memberId") instanceof Number id))
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in first");
    return id.longValue();
  }

  @GetMapping
  public Object settings(HttpSession session) {
    var rows = db.queryForList("""
      SELECT latitude AS "latitude", longitude AS "longitude", radius_km AS "radius",
      category AS "category", kind AS "kind" FROM nearby_alerts WHERE member_id = ?
      """, member(session));
    return rows.isEmpty() ? Map.of("enabled", false) : Map.of("enabled", true, "settings", rows.get(0));
  }

  @PostMapping
  public Object save(@RequestBody Map<String, Object> body, HttpSession session) {
    long id = member(session);
    if (Boolean.FALSE.equals(body.get("enabled"))) {
      db.update("DELETE FROM nearby_alerts WHERE member_id = ?", id);
      return Map.of("enabled", false);
    }
    Double lat = CommunityFeatures.coordinate(body.get("latitude"), 90);
    Double lon = CommunityFeatures.coordinate(body.get("longitude"), 180);
    Double radius = CommunityFeatures.coordinate(body.get("radius"), 50);
    String category = String.valueOf(body.getOrDefault("category", "All"));
    String kind = String.valueOf(body.getOrDefault("kind", "ALL"));
    if (lat == null || lon == null || radius == null || radius < 1 ||
        !CATEGORIES.contains(category) || !List.of("ALL", "LOST", "FOUND").contains(kind))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter valid coordinates, radius (1–50 km), category and type");
    int changed = db.update("""
      UPDATE nearby_alerts SET latitude = ?, longitude = ?, radius_km = ?, category = ?, kind = ? WHERE member_id = ?
      """, lat, lon, radius, category, kind, id);
    if (changed == 0) db.update("""
      INSERT INTO nearby_alerts(latitude,longitude,radius_km,category,kind,member_id) VALUES(?,?,?,?,?,?)
      """, lat, lon, radius, category, kind, id);
    return Map.of("enabled", true);
  }

  public void notifyReport(long report, long owner, String title, String kind, String category,
      Double lat, Double lon) {
    if (lat == null || lon == null) return;
    var rows = db.queryForList("""
      SELECT member_id, latitude, longitude, radius_km FROM nearby_alerts
      WHERE member_id <> ? AND (category = 'All' OR category = ?) AND (kind = 'ALL' OR kind = ?)
      """, owner, category, kind);
    for (var row : rows) {
      double distance = CommunityFeatures.distanceKm(lat, lon, ((Number) row.get("latitude")).doubleValue(),
        ((Number) row.get("longitude")).doubleValue());
      if (distance <= ((Number) row.get("radius_km")).doubleValue()) {
        long member = ((Number) row.get("member_id")).longValue();
        features.notifyMember(member, "nearby:" + report + ":" + member,
          "New " + kind.toLowerCase(java.util.Locale.ROOT) + " report nearby: " + title, report);
      }
    }
  }
}
