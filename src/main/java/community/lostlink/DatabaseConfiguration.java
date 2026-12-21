package community.lostlink;

import java.net.URI;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@ConditionalOnProperty(name = "DATABASE_URL")
public class DatabaseConfiguration {
  @Bean
  public DataSource renderDataSource(Environment environment) {
    return createDataSource(environment.getRequiredProperty("DATABASE_URL"));
  }

  static HikariDataSource createDataSource(String connectionUrl) {
    URI uri = URI.create(connectionUrl);
    if (!"postgres".equals(uri.getScheme()) && !"postgresql".equals(uri.getScheme())) {
      throw new IllegalArgumentException("DATABASE_URL must be a PostgreSQL URL");
    }
    String authority = uri.getRawAuthority();
    String userInfo = uri.getUserInfo();
    String host = authority.substring(authority.lastIndexOf('@') + 1);
    String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
    HikariDataSource dataSource = new HikariDataSource();
    dataSource.setJdbcUrl("jdbc:postgresql://" + host + uri.getRawPath() + query);
    if (userInfo != null) {
      String[] parts = userInfo.split(":", 2);
      dataSource.setUsername(parts[0]);
      if (parts.length == 2) dataSource.setPassword(parts[1]);
    }
    dataSource.setMaximumPoolSize(5);
    return dataSource;
  }
}
