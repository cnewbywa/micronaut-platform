package io.github.cnewbywa.platform.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cnewbywa.platform.test.SharedPostgres;
import io.micronaut.context.annotation.Property;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest(transactional = false)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Property(name = "flyway.datasources.default.enabled", value = "true")
@Property(name = "flyway.datasources.default.locations", value = "classpath:db/platform")
class OutboxPublisherTest implements TestPropertyProvider {

  @Serdeable
  record Created(String handle) {}

  @Singleton
  static class Writer {
    @Inject OutboxPublisher outbox;

    @Transactional
    void writePayload(Object payload) {
      outbox.publish("account", Uuid7.next(), "user-registered", payload);
    }

    @Transactional
    UUID write(UUID aggregate, boolean fail) {
      outbox.publish("account", aggregate, "user-registered", new Created("anne"));
      if (fail) {
        throw new IllegalStateException("rolled back");
      }
      return aggregate;
    }
  }

  @Inject Writer writer;
  @Inject OutboxPublisher outbox;
  private Map<String, String> database = Map.of();

  @Override
  public Map<String, String> getProperties() {
    database = SharedPostgres.newDatabase("outbox_test");
    return database;
  }

  private java.sql.Connection connect() throws SQLException {
    return java.sql.DriverManager.getConnection(
        database.get("datasources.default.url"),
        database.get("datasources.default.username"),
        database.get("datasources.default.password"));
  }

  @Test
  @DisplayName("an event is stored with the change that caused it, as JSON, unpublished")
  void storesEvent() throws SQLException {
    var aggregate = Uuid7.next();
    writer.write(aggregate, false);

    try (var c = connect();
        var statement =
            c.prepareStatement(
                "select event_type, payload->>'handle', published_at is null,"
                    + " created_at is not null from platform_outbox where aggregate_id = ?")) {
      statement.setObject(1, aggregate);
      var rows = statement.executeQuery();
      assertThat(rows.next()).isTrue();
      assertThat(rows.getString(1)).isEqualTo("user-registered");
      assertThat(rows.getString(2)).isEqualTo("anne");
      assertThat(rows.getBoolean(3)).isTrue();
      assertThat(rows.getBoolean(4)).isTrue();
    }
  }

  private int rows() throws SQLException {
    try (var c = connect();
        var statement = c.createStatement();
        var result = statement.executeQuery("select count(*) from platform_outbox")) {
      result.next();
      return result.getInt(1);
    }
  }

  @Test
  @DisplayName("a payload the database refuses is reported as a failure to write, nothing stored")
  void databaseRefusesPayload() throws SQLException {
    var before = rows();

    // JSON allows U+0000 in a string; jsonb does not.
    assertThatThrownBy(() -> writer.writePayload(new Created("a\u0000b")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("could not write the outbox row");

    assertThat(rows()).isEqualTo(before);
  }

  @Test
  @DisplayName("publishing outside a transaction is refused")
  void needsATransaction() {
    assertThatThrownBy(
            () -> outbox.publish("account", Uuid7.next(), "user-registered", new Created("x")))
        .isInstanceOf(io.micronaut.data.connection.exceptions.NoConnectionException.class);
  }

  @Test
  @DisplayName("a missing platform migration is reported with the fix")
  void missingTable() throws SQLException {
    try (var c = connect();
        var statement = c.createStatement()) {
      statement.execute("alter table platform_outbox rename to platform_outbox_away");
      try {
        assertThatThrownBy(() -> writer.writePayload(new Created("x")))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("classpath:db/platform");
      } finally {
        statement.execute("alter table platform_outbox_away rename to platform_outbox");
      }
    }
  }

  @Test
  @DisplayName("a payload that cannot be written as JSON is reported, nothing is stored")
  void unserializablePayload() throws SQLException {
    var before = rows();

    assertThatThrownBy(() -> writer.writePayload(new Object()))
        .isInstanceOf(java.io.UncheckedIOException.class);

    assertThat(rows()).isEqualTo(before);
  }

  @Test
  @DisplayName("the event disappears with the transaction when the change fails")
  void rollsBackWithTheChange() throws SQLException {
    var aggregate = Uuid7.next();
    assertThatThrownBy(() -> writer.write(aggregate, true))
        .isInstanceOf(IllegalStateException.class);

    try (var c = connect();
        var statement =
            c.prepareStatement("select count(*) from platform_outbox where aggregate_id = ?")) {
      statement.setObject(1, aggregate);
      var rows = statement.executeQuery();
      rows.next();
      assertThat(rows.getInt(1)).isZero();
    }
  }
}
