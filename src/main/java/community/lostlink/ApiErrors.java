package community.lostlink;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrors {
  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Map<String, String>> handle(ResponseStatusException error) {
    return ResponseEntity.status(error.getStatusCode())
      .body(Map.of("detail", error.getReason() == null ? "Request failed" : error.getReason()));
  }
}

