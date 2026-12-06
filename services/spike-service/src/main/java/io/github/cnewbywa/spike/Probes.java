package io.github.cnewbywa.spike;

import com.clickhouse.jdbc.ClickHouseDriver;
import io.micronaut.serde.ObjectMapper;
import io.opentelemetry.api.trace.Tracer;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * Each probe touches one risky library the way a service will; infrastructure-backed ones need env.
 */
@Singleton
public class Probes {

  private final ObjectMapper mapper;
  private final Tracer tracer;
  private final OpenFgaRest openFga;
  private final jakarta.inject.Provider<javax.sql.DataSource> dataSource;

  Probes(
      ObjectMapper mapper,
      io.opentelemetry.api.OpenTelemetry openTelemetry,
      OpenFgaRest openFga,
      jakarta.inject.Provider<javax.sql.DataSource> dataSource) {
    this.dataSource = dataSource;
    this.mapper = mapper;
    this.openFga = openFga;
    this.tracer = openTelemetry.getTracer("spike");
  }

  public Map<String, String> runAll() {
    var results = new LinkedHashMap<String, String>();
    run(results, "debezium-outbox", this::outbox);
    run(results, "opentelemetry", this::otel);
    run(results, "flyway-postgres", this::flyway);
    run(results, "kafka", this::kafka);
    run(results, "clickhouse-jdbc", this::clickhouse);
    run(results, "openfga-rest", this::openfgaRest);
    return results;
  }

  private static void run(Map<String, String> results, String name, Callable<String> probe) {
    try {
      results.put(name, "ok: " + probe.call());
    } catch (SkippedException e) {
      results.put(name, "skipped: " + e.getMessage());
    } catch (Exception | LinkageError e) {
      results.put(name, "FAILED: " + e);
    }
  }

  private String outbox() throws IOException {
    var json =
        """
        {"id":"7f1b2d9e-0c55-4c52-9d3c-1a0f3b8f2a11","type":"PostCreated",
         "payload":{"postId":"p1","audience":["team","public"],"edited":false,"n":3}}\
        """;
    var envelope = java.util.Objects.requireNonNull(mapper.readValue(json, OutboxEnvelope.class));
    var back = mapper.writeValueAsString(envelope);
    return envelope.type() + " " + envelope.payload().keySet() + " roundtrip " + back.length();
  }

  private String otel() {
    var span = tracer.spanBuilder("spike").startSpan();
    try {
      return "span " + span.getSpanContext().getSpanId();
    } finally {
      span.end();
    }
  }

  private String flyway() throws SQLException {
    need("SPIKE_FLYWAY");
    try (var c = dataSource.get().getConnection();
        var rs =
            c.createStatement()
                .executeQuery(
                    "select (select count(*) from flyway_schema_history where success), "
                        + "(select count(*) from spike_event)")) {
      rs.next();
      return rs.getInt(1) + " migration(s) applied at startup, spike_event rows " + rs.getInt(2);
    }
  }

  private String kafka() throws InterruptedException, ExecutionException {
    var bootstrap = need("SPIKE_KAFKA");
    var topic = "spike-" + UUID.randomUUID();
    var props = new Properties();
    props.put("bootstrap.servers", bootstrap);
    props.put("key.serializer", StringSerializer.class.getName());
    props.put("value.serializer", StringSerializer.class.getName());
    try (var producer = new KafkaProducer<String, String>(props)) {
      producer.send(new ProducerRecord<>(topic, "k", "v")).get();
    }
    var cprops = new Properties();
    cprops.put("bootstrap.servers", bootstrap);
    cprops.put("group.id", topic);
    cprops.put("auto.offset.reset", "earliest");
    cprops.put("key.deserializer", StringDeserializer.class.getName());
    cprops.put("value.deserializer", StringDeserializer.class.getName());
    try (var consumer = new KafkaConsumer<String, String>(cprops)) {
      consumer.subscribe(List.of(topic));
      for (int i = 0; i < 20; i++) {
        var records = consumer.poll(Duration.ofMillis(500));
        if (!records.isEmpty()) {
          return "produced and consumed " + records.iterator().next().value();
        }
      }
    }
    throw new IllegalStateException("nothing consumed");
  }

  private String clickhouse() throws SQLException {
    var url = need("SPIKE_CLICKHOUSE_URL");
    DriverManager.registerDriver(new ClickHouseDriver());
    try (var c =
            DriverManager.getConnection(
                url,
                env("SPIKE_CLICKHOUSE_USER", "default"),
                env("SPIKE_CLICKHOUSE_PASSWORD", ""));
        var rs = c.createStatement().executeQuery("select version(), 40 + 2")) {
      rs.next();
      return "version " + rs.getString(1) + ", 40+2=" + rs.getInt(2);
    }
  }

  private String openfgaRest() {
    need("SPIKE_OPENFGA_URL");
    var store = openFga.createStore(Map.of("name", "spike-" + UUID.randomUUID()));
    var storeId = String.valueOf(store.get("id"));
    var model =
        openFga.writeModel(
            storeId,
            Map.of(
                "schema_version",
                "1.1",
                "type_definitions",
                List.of(
                    Map.of("type", "user"),
                    Map.of(
                        "type",
                        "document",
                        "relations",
                        Map.of("viewer", Map.of("this", Map.of())),
                        "metadata",
                        Map.of(
                            "relations",
                            Map.of(
                                "viewer",
                                Map.of(
                                    "directly_related_user_types",
                                    List.of(Map.of("type", "user")))))))));
    var modelId = String.valueOf(model.get("authorization_model_id"));
    var tuple = Map.of("user", "user:anne", "relation", "viewer", "object", "document:plan");
    openFga.write(
        storeId,
        Map.of("authorization_model_id", modelId, "writes", Map.of("tuple_keys", List.of(tuple))));
    var check =
        openFga.check(storeId, Map.of("authorization_model_id", modelId, "tuple_key", tuple));
    return "store " + storeId + " check allowed=" + check.get("allowed");
  }

  private static String need(String name) {
    var value = System.getenv(name);
    if (value == null || value.isBlank()) {
      throw new SkippedException(name + " not set");
    }
    return value;
  }

  private static String env(String name, String fallback) {
    var value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value;
  }

  private static final class SkippedException extends RuntimeException {
    SkippedException(String message) {
      super(message, null, false, false);
    }
  }
}
