package community.lostlink;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
@ConditionalOnProperty(name = "moderation-console")
public class ModerationConsole implements CommandLineRunner {
  private final JdbcTemplate db;
  private final Environment environment;
  private final ConfigurableApplicationContext context;

  public ModerationConsole(JdbcTemplate db, Environment environment, ConfigurableApplicationContext context) {
    this.db = db;
    this.environment = environment;
    this.context = context;
  }

  @Override
  public void run(String... args) throws Exception {
    if (!"none".equals(environment.getProperty("spring.main.web-application-type")))
      throw new IllegalArgumentException("Run the moderation console with web-application-type=none");
    String action = environment.getRequiredProperty("moderation-console");
    if (action.equals("archive")) {
      long id = Long.parseLong(environment.getRequiredProperty("moderation-report-id"));
      int changed = db.update("UPDATE reports SET archived = TRUE WHERE id = ?", id);
      db.update("UPDATE report_flags SET status = 'REVIEWED' WHERE report_id = ?", id);
      System.out.println("Archived reports: " + changed);
    } else if (action.equals("dismiss")) {
      long id = Long.parseLong(environment.getRequiredProperty("moderation-flag-id"));
      int changed = db.update("UPDATE report_flags SET status = 'DISMISSED' WHERE id = ?", id);
      System.out.println("Dismissed flags: " + changed);
    } else if (!action.equals("queue") && !action.equals("dashboard")) {
      throw new IllegalArgumentException("Use queue, dashboard, archive or dismiss");
    }
    System.out.println("LostLink moderation queue");
    var flags = db.queryForList("""
      SELECT f.id AS "flagId", f.report_id AS "reportId", r.title AS "title",
      f.reason AS "reason", f.created_at AS "createdAt"
      FROM report_flags f JOIN reports r ON r.id = f.report_id
      WHERE f.status = 'OPEN' ORDER BY f.id
      """);
    if (flags.isEmpty()) System.out.println("No open flags.");
    else flags.forEach(System.out::println);
    if (action.equals("dashboard")) {
      var html = new StringBuilder("""
        <!doctype html><html lang="en"><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>LostLink moderation dashboard</title>
        <style>body{font:16px system-ui;max-width:960px;margin:40px auto;padding:16px;color:#263d35}
        article{border:1px solid #ccd8cc;border-radius:12px;padding:16px;margin:12px 0}
        code{background:#edf1ea;padding:4px;overflow-wrap:anywhere}</style>
        <h1>LostLink moderation dashboard</h1><p>Open flags and report review actions.</p>
        """);
      html.append("<p>Open flags: ").append(flags.size()).append("</p>");
      for (var flag : flags) {
        html.append("<article><h2>").append(escape(flag.get("title"))).append("</h2><p>")
          .append(escape(flag.get("reason"))).append("</p><p>Report ")
          .append(escape(flag.get("reportId"))).append(" · Flag ").append(escape(flag.get("flagId")))
          .append("</p><p>Archive with <code>--moderation-console=archive --moderation-report-id=")
          .append(escape(flag.get("reportId"))).append("</code></p><p>Dismiss with <code>--moderation-console=dismiss --moderation-flag-id=")
          .append(escape(flag.get("flagId"))).append("</code></p></article>");
      }
      html.append("</html>");
      Path path = Path.of("moderation-dashboard.html").toAbsolutePath();
      Files.writeString(path, html);
      System.out.println("Dashboard written to " + path);
    }
    context.close();
  }

  private String escape(Object value) { return HtmlUtils.htmlEscape(String.valueOf(value)); }
}
