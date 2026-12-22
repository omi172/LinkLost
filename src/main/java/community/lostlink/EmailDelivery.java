package community.lostlink;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailDelivery {
  private final ObjectProvider<JavaMailSender> smtp;
  private final String from;
  private final String resendKey;
  private final ObjectMapper json;
  private final HttpClient client;
  private final URI endpoint;

  @Autowired
  public EmailDelivery(ObjectProvider<JavaMailSender> smtp,
      @Value("${lostlink.mail.from:}") String from,
      @Value("${lostlink.mail.resend-api-key:}") String resendKey, ObjectMapper json) {
    this(smtp, from, resendKey, json,
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
      URI.create("https://api.resend.com/emails"));
  }

  EmailDelivery(ObjectProvider<JavaMailSender> smtp, String from, String resendKey,
      ObjectMapper json, HttpClient client, URI endpoint) {
    this.smtp = smtp;
    this.from = from;
    this.resendKey = resendKey;
    this.json = json;
    this.client = client;
    this.endpoint = endpoint;
  }

  public boolean configured() {
    return !from.isBlank() && (!resendKey.isBlank() || smtp.getIfAvailable() != null);
  }

  public void send(String to, String subject, String body) {
    if (!configured()) throw new IllegalStateException("Email delivery is not configured");
    if (resendKey.isBlank()) {
      var message = new SimpleMailMessage();
      message.setFrom(from);
      message.setTo(to);
      message.setSubject(subject);
      message.setText(body);
      smtp.getIfAvailable().send(message);
      return;
    }
    try {
      String payload = json.writeValueAsString(Map.of(
        "from", from, "to", List.of(to), "subject", subject, "text", body));
      var request = HttpRequest.newBuilder(endpoint)
        .timeout(Duration.ofSeconds(20))
        .header("Authorization", "Bearer " + resendKey)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
      var response = client.send(request, HttpResponse.BodyHandlers.discarding());
      if (response.statusCode() < 200 || response.statusCode() >= 300)
        throw new IllegalStateException("Email provider returned HTTP " + response.statusCode());
    } catch (IOException error) {
      throw new IllegalStateException("Email provider request failed", error);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Email provider request interrupted", error);
    }
  }
}
