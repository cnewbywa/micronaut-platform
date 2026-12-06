package io.github.cnewbywa.spike;

import io.micronaut.serde.annotation.Serdeable;
import java.util.Map;

/** The shape Debezium's outbox event router writes to Kafka: key plus a JSON payload. */
@Serdeable
public record OutboxEnvelope(String id, String type, Map<String, Object> payload) {}
