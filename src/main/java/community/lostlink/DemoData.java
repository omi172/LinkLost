package community.lostlink;

import java.time.LocalDate;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DemoData implements CommandLineRunner {
  private final JdbcTemplate db;

  public DemoData(JdbcTemplate db) { this.db = db; }

  @Override
  @Transactional
  public void run(String... args) {
    if (db.queryForObject("SELECT COUNT(*) FROM members", Integer.class) > 0) return;
    String hash = new BCryptPasswordEncoder().encode("community123");
    String[] names = {"Maya Chen", "Alex Rivera", "Sam Patel", "Jordan Lee", "Taylor Brooks"};
    for (int i = 0; i < names.length; i++) {
      db.update("INSERT INTO members(display_name,email,password_hash) VALUES(?,?,?)",
        names[i], i == 0 ? "demo@lostlink.local" : "member" + i + "@lostlink.local", hash);
    }
    String[][] items = {
      {"Canvas tote bag", "FOUND", "Bags", "Central Library", "tote"},
      {"Wireless headphones", "LOST", "Electronics", "Riverside Park", "headphones"},
      {"Silver key ring", "FOUND", "Accessories", "Market Square", "keys"},
      {"Insulated water bottle", "LOST", "Other", "North Campus", "bottle"},
      {"Brown leather wallet", "FOUND", "Accessories", "Union Station", "wallet"},
      {"Black wristwatch", "LOST", "Accessories", "City Museum", "watch"}
    };
    String[] descriptions = {
      "A cream canvas tote with green handles, left near the reading area.",
      "Over-ear headphones with a matte finish. Last seen by the park benches.",
      "A small set of keys on a round silver ring near the market entrance.",
      "A reusable bottle with a carry loop, missing after a morning class.",
      "A brown wallet found near the ticket machines. Please describe the contents.",
      "A dark wristwatch last seen near the museum café."
    };
    // Illustrative locations for the fictional demo reports.
    double[][] pins = {{51.5074, -0.1278}, {51.5090, -0.1400}, {51.5110, -0.1190},
      {51.5150, -0.1300}, {51.5050, -0.1130}, {51.5190, -0.1260}};
    for (int i = 0; i < items.length; i++) {
      String[] item = items[i];
      long owner = db.queryForObject("SELECT id FROM members WHERE email = ?", Long.class,
        "member" + (1 + i % 4) + "@lostlink.local");
      db.update("INSERT INTO reports(owner_id,title,kind,category,location_text,item_date,description,image_path,created_at,latitude,longitude) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
        owner, item[0], item[1], item[2], item[3], LocalDate.now().minusDays(1 + i),
        descriptions[i], "/art/" + item[4] + ".svg", java.sql.Timestamp.valueOf(LocalDate.now().atStartOfDay().minusHours(i * 3L)),
        pins[i][0], pins[i][1]);
    }
  }
}

