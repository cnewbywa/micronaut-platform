package io.github.cnewbywa.platform.test;

import java.util.Map;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** One PostgreSQL container for the whole test run; each test class gets its own database. */
public final class SharedPostgres {

  /** Same version as Compose: shared components use one version everywhere. */
  static final String IMAGE = "postgres:18.7";

  private static final PostgreSQLContainer CONTAINER = new PostgreSQLContainer(IMAGE);

  static {
    CONTAINER.start();
  }

  private SharedPostgres() {}

  /** Datasource properties pointing at a new, empty database. */
  public static Map<String, String> newDatabase(String name) {
    try (var connection = CONTAINER.createConnection("");
        var statement = connection.createStatement()) {
      statement.execute("create database \"" + name.replace("\"", "") + "\"");
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException("could not create database " + name, e);
    }
    var url = CONTAINER.getJdbcUrl().replaceFirst("/[^/?]*(\\?|$)", "/" + name + "$1");
    return Map.of(
        "datasources.default.url",
        url,
        "datasources.default.username",
        CONTAINER.getUsername(),
        "datasources.default.password",
        CONTAINER.getPassword(),
        "datasources.default.driver-class-name",
        "org.postgresql.Driver");
  }
}
