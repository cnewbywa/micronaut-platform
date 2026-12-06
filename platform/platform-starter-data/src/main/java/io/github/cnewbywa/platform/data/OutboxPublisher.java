package io.github.cnewbywa.platform.data;

import io.micronaut.serde.ObjectMapper;
import io.micronaut.transaction.TransactionOperations;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Records a domain event in the service's own database, in the same transaction as the change that
 * caused it. A relay (Debezium, once the broker exists) publishes the rows; until then they wait.
 * Nothing prunes the table yet: retention and erasure come with the relay.
 */
@Singleton
public class OutboxPublisher {

  /** PostgreSQL: undefined_table. */
  private static final String MISSING_TABLE = "42P01";

  private static final String INSERT =
      "insert into platform_outbox (id, aggregate_type, aggregate_id, event_type, payload, created_at)"
          + " values (?, ?, ?, ?, cast(? as jsonb), ?)";

  private final TransactionOperations<Connection> transactions;
  private final ObjectMapper mapper;

  OutboxPublisher(TransactionOperations<Connection> transactions, ObjectMapper mapper) {
    this.transactions = transactions;
    this.mapper = mapper;
  }

  /** Adds an event to the outbox; must be called inside the transaction that made the change. */
  public UUID publish(String aggregateType, UUID aggregateId, String eventType, Object payload) {
    var id = Uuid7.next();
    try (var statement = transactions.getConnection().prepareStatement(INSERT)) {
      statement.setObject(1, id);
      statement.setString(2, aggregateType);
      statement.setObject(3, aggregateId);
      statement.setString(4, eventType);
      statement.setString(5, mapper.writeValueAsString(payload));
      statement.setObject(6, OffsetDateTime.now(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE);
      statement.executeUpdate();
      return id;
    } catch (SQLException e) {
      if (MISSING_TABLE.equals(e.getSQLState())) {
        throw new IllegalStateException(
            "platform_outbox does not exist: add classpath:db/platform to the Flyway locations", e);
      }
      throw new IllegalStateException("could not write the outbox row", e);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
