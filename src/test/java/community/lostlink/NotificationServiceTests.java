package community.lostlink;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:notification-test;DB_CLOSE_DELAY=-1")
class NotificationServiceTests {
  @Autowired JdbcTemplate db;
  @Autowired ApplicationEventPublisher events;

  private long member(String email) {
    db.update("INSERT INTO members(display_name,email,password_hash) VALUES(?,?,?)", "Test member", email, "unused");
    return db.queryForObject("SELECT id FROM members WHERE email = ?", Long.class, email);
  }

  private NotificationService service(JavaMailSender sender) {
    var beans = new StaticListableBeanFactory();
    beans.addBean("mail", sender);
    var delivery = new EmailDelivery(beans.getBeanProvider(JavaMailSender.class),
      "lostlink@example.com", "", new com.fasterxml.jackson.databind.ObjectMapper());
    return new NotificationService(db, delivery, events);
  }

  @Test
  void preferencesDeduplicationAndReadFilters() {
    var service = service(mock(JavaMailSender.class));
    long user = member("preferences@example.com");
    long report = db.queryForObject("SELECT MIN(id) FROM reports", Long.class);
    service.notifyMember(user, "match:preferences", "Possible match", report);
    service.savePreferences(user, true, Map.of("MESSAGE", false));
    service.notifyMember(user, "message:preferences", "New message", report);
    service.notifyMember(user, "match:preferences-new", "Another match", report);
    service.notifyMember(user, "match:preferences-new", "Duplicate", report);
    assertEquals(3, service.summary(user).get("unread"));
    assertEquals(1, service.list(user, true, "MESSAGE", null, 30).size());
    assertEquals("SKIPPED", service.list(user, true, "MESSAGE", null, 30).get(0).get("emailState"));
    assertEquals("PENDING", service.list(user, true, "MATCH", null, 30).get(0).get("emailState"));
    var page = service.list(user, true, null, null, 1);
    long id = ((Number) page.get(0).get("id")).longValue();
    assertEquals(1, service.list(user, true, null, id, 1).size());
    service.markRead(user, id);
    assertEquals(2, service.summary(user).get("unread"));
    service.savePreferences(user, false, Map.of());
    assertEquals("SKIPPED", service.list(user, false, "MATCH", null, 1).get(0).get("emailState"));
  }

  @Test
  void failedDeliveryRetriesAndCanBeRequeued() {
    JavaMailSender sender = mock(JavaMailSender.class);
    doThrow(new MailSendException("Temporary failure")).when(sender).send(any(SimpleMailMessage.class));
    var service = service(sender);
    long user = member("delivery@example.com");
    long report = db.queryForObject("SELECT MIN(id) FROM reports", Long.class);
    service.savePreferences(user, true, Map.of());
    service.notifyMember(user, "message:delivery-test", "New message", report);
    long id = ((Number) service.list(user, false, null, null, 1).get(0).get("id")).longValue();
    for (int i = 0; i < 5; i++) {
      db.update("UPDATE notifications SET next_attempt_at = NULL WHERE id = ?", id);
      service.deliverEmail();
    }
    assertEquals("FAILED", service.list(user, false, null, null, 1).get(0).get("emailState"));
    service.retryEmail(user, id);
    reset(sender);
    service.deliverEmail();
    assertEquals("SENT", service.list(user, false, null, null, 1).get(0).get("emailState"));
    verify(sender).send(any(SimpleMailMessage.class));
  }
}
