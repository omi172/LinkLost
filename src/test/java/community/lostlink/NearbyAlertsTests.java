package community.lostlink;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:nearby-test;DB_CLOSE_DELAY=-1")
class NearbyAlertsTests {
  @Autowired JdbcTemplate db;
  @Autowired NearbyAlerts nearby;

  @Test
  void alertsRespectRadiusFiltersAndDeduplicate() {
    db.update("INSERT INTO members(display_name,email,password_hash) VALUES(?,?,?)", "Nearby", "nearby@example.com", "unused");
    long member = db.queryForObject("SELECT id FROM members WHERE email = ?", Long.class, "nearby@example.com");
    long report = db.queryForObject("SELECT MIN(id) FROM reports", Long.class);
    var session = new MockHttpSession();
    session.setAttribute("memberId", member);
    nearby.save(Map.of("latitude", 12.0, "longitude", 77.0, "radius", 5, "category", "Bags", "kind", "FOUND"), session);
    nearby.notifyReport(report, member + 1, "Bag", "LOST", "Bags", 12.0, 77.0);
    nearby.notifyReport(report, member + 1, "Bag", "FOUND", "Bags", 13.0, 77.0);
    nearby.notifyReport(report, member, "Bag", "FOUND", "Bags", 12.0, 77.0);
    assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ?", Integer.class, member));
    nearby.notifyReport(report, member + 1, "Bag", "FOUND", "Bags", 12.01, 77.0);
    nearby.notifyReport(report, member + 1, "Bag", "FOUND", "Bags", 12.01, 77.0);
    assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ? AND kind = 'NEARBY'", Integer.class, member));
    nearby.save(Map.of("enabled", false), session);
    assertEquals(false, ((Map<?, ?>) nearby.settings(session)).get("enabled"));
    assertThrows(ResponseStatusException.class, () -> nearby.save(Map.of("latitude", 91), session));
  }
}
