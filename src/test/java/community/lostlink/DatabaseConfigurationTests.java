package community.lostlink;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseConfigurationTests {
  @Test
  void convertsRenderConnectionUrlForJdbc() {
    try (HikariDataSource dataSource = DatabaseConfiguration.createDataSource(
      "postgres://example:sample@db.internal:5432/lostlink?sslmode=require")) {
      assertEquals("jdbc:postgresql://db.internal:5432/lostlink?sslmode=require", dataSource.getJdbcUrl());
      assertEquals("example", dataSource.getUsername());
      assertEquals("sample", dataSource.getPassword());
    }
  }

  @Test
  void rejectsNonPostgresUrls() {
    assertThrows(IllegalArgumentException.class,
      () -> DatabaseConfiguration.createDataSource("jdbc:h2:mem:example"));
  }
}
