package community.lostlink;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:lostlink-features;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class FeaturesTests {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate db;
  @Autowired CommunityFeatures features;

  private MockHttpSession register(String email) throws Exception {
    MvcResult result = mvc.perform(post("/api/register").contentType("application/json")
      .content(json.writeValueAsString(Map.of("name", email, "email", email, "password", "password123"))))
      .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void claimsFlagsPreferencesAndCoordinates() throws Exception {
    MockHttpSession owner = register("features-owner@example.com");
    MockHttpSession claimant = register("features-claimant@example.com");
    String report = json.writeValueAsString(Map.of("title", "Green backpack", "kind", "FOUND",
      "category", "Bags", "location", "Central station", "date", LocalDate.now().toString(),
      "description", "A green backpack", "latitude", 51.5, "longitude", -0.12));
    mvc.perform(post("/api/reports").session(owner).contentType("application/json").content(report))
      .andExpect(status().isOk());
    MvcResult listing = mvc.perform(get("/api/reports")).andExpect(status().isOk()).andReturn();
    var rows = json.readTree(listing.getResponse().getContentAsString());
    long id = 0;
    for (var row : rows) if (row.get("title").asText().equals("Green backpack")) {
      id = row.get("id").asLong();
      assertEquals(51.5, row.get("latitude").asDouble());
    }
    assertTrue(id > 0);
    mvc.perform(post("/api/reports/" + id + "/claims").session(claimant).contentType("application/json")
      .content("{\"proof\":\"It has a blue notebook inside\"}")).andExpect(status().isOk());
    MvcResult claims = mvc.perform(get("/api/claims").session(owner)).andExpect(status().isOk())
      .andExpect(jsonPath("$[0].status").value("PENDING")).andReturn();
    long claimId = json.readTree(claims.getResponse().getContentAsString()).get(0).get("id").asLong();
    mvc.perform(get("/api/notifications").session(owner)).andExpect(status().isOk())
      .andExpect(jsonPath("$[0].reportId").value(id));
    mvc.perform(post("/api/reports/" + id + "/flag").session(claimant).contentType("application/json")
      .content("{\"reason\":\"Needs review\"}")).andExpect(status().isOk());
    mvc.perform(post("/api/claims/" + claimId + "/decision").session(owner).contentType("application/json")
      .content("{\"status\":\"ACCEPTED\"}")).andExpect(status().isOk());
    mvc.perform(post("/api/preferences").session(claimant).contentType("application/json")
      .content("{\"emailNotifications\":true}")).andExpect(status().isOk())
      .andExpect(jsonPath("$.emailNotifications").value(true));
    mvc.perform(get("/api/stats")).andExpect(status().isOk()).andExpect(jsonPath("$.total").exists());
  }

  @Test
  void matchingUsesDistanceAndSharedDetails() {
    assertEquals(0, CommunityFeatures.distanceKm(0, 0, 0, 0), 0.001);
    var lost = Map.<String, Object>of("id", 1, "kind", "LOST", "category", "Bags",
      "date", "2026-01-01", "title", "Blue bag", "description", "Canvas bag", "location", "Central station");
    var found = Map.<String, Object>of("id", 2, "kind", "FOUND", "category", "Bags",
      "date", "2026-01-02", "title", "Blue bag", "description", "Canvas bag", "location", "Central station");
    assertTrue(CommunityFeatures.matchScore(lost, found) >= 70);
  }

  @Test
  void scheduledWorkFindsMatchesAndArchivesOldReports() {
    long first = db.queryForObject("SELECT id FROM members WHERE email = 'demo@lostlink.local'", Long.class);
    long second = db.queryForObject("SELECT id FROM members WHERE email = 'member1@lostlink.local'", Long.class);
    db.update("""
      INSERT INTO reports(owner_id,title,kind,category,location_text,item_date,description)
      VALUES(?, 'Test red backpack', 'LOST', 'Bags', 'Central station', ?, 'Red canvas backpack')
      """, first, java.sql.Date.valueOf(LocalDate.now()));
    db.update("""
      INSERT INTO reports(owner_id,title,kind,category,location_text,item_date,description)
      VALUES(?, 'Test red backpack found', 'FOUND', 'Bags', 'Central station', ?, 'Red canvas backpack')
      """, second, java.sql.Date.valueOf(LocalDate.now()));
    db.update("""
      INSERT INTO reports(owner_id,title,kind,category,location_text,item_date,description,created_at)
      VALUES(?, 'Old test report', 'LOST', 'Other', 'Station', ?, 'Old report', ?)
      """, first, java.sql.Date.valueOf(LocalDate.now().minusDays(100)),
      java.sql.Timestamp.valueOf(LocalDate.now().minusDays(100).atStartOfDay()));
    features.archiveAndMatch();
    assertTrue(db.queryForObject("SELECT archived FROM reports WHERE title = 'Old test report'", Boolean.class));
    assertTrue(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE message = 'Possible match for Test red backpack'", Integer.class) > 0);
  }
}
