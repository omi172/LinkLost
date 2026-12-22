package community.lostlink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import static org.junit.jupiter.api.Assertions.*;

class EmailDeliveryTests {
  @Test
  void resendSendsJsonAndReportsFailures() throws Exception {
    var status = new AtomicInteger(200);
    var body = new StringBuilder();
    var authorization = new StringBuilder();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/emails", exchange -> {
      authorization.append(exchange.getRequestHeaders().getFirst("Authorization"));
      body.append(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      exchange.sendResponseHeaders(status.get(), -1);
      exchange.close();
    });
    server.start();
    try {
      var json = new ObjectMapper();
      var smtp = new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class);
      var delivery = new EmailDelivery(smtp, "LostLink <sender@example.com>", "test-key",
        json, HttpClient.newHttpClient(), URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/emails"));
      assertTrue(delivery.configured());
      delivery.send("member@example.com", "LostLink notification", "New message");
      assertEquals("Bearer test-key", authorization.toString());
      var payload = json.readTree(body.toString());
      assertEquals("member@example.com", payload.get("to").get(0).asText());
      assertEquals("New message", payload.get("text").asText());
      status.set(429);
      assertThrows(IllegalStateException.class, () -> delivery.send("member@example.com", "Test", "Test"));
    } finally {
      server.stop(0);
    }
  }
}
