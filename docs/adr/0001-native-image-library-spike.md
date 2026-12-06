# 1. Native-image spike on the risky libraries

Status: accepted (phase 1). Code: `services/spike-service` (not published as an image).

## Context

Every service must pass the native build. The plans name the libraries most likely to break it. This
spike exercises each one the way a service will, on the JVM and as a native binary, against real
infrastructure: PostgreSQL 18.7 (Compose), Kafka 4.4.0, ClickHouse 26.8, OpenFGA 1.23.0.
`GET /spike` runs one probe per library; `POST /mcp` serves an MCP tool.

## Result

| Library (version)                                                | JVM | Native | Notes                                                                                                    |
| ---------------------------------------------------------------- | --- | ------ | -------------------------------------------------------------------------------------------------------- |
| Flyway 12.11 through `micronaut-flyway` 8.1.1                    | yes | yes    | Resources must be listed (see below); the raw Flyway API found no migrations in the native image.        |
| PostgreSQL JDBC + Hikari                                         | yes | yes    |                                                                                                          |
| Kafka client 4.3.1 (producer and consumer, KRaft broker 4.4.0)   | yes | yes    | No extra metadata needed.                                                                                |
| ClickHouse JDBC 0.11.3 (plain artifact, not `all`)               | yes | yes    | Pulls `lz4-java` 1.11.4 and a `cloud` zstd-jni; pin both (see below).                                    |
| MCP through `micronaut-mcp-server-java-sdk` 2.1.0 (SDK 2.0.1)    | yes | yes    | `tools/list` and `tools/call` over `/mcp`. Needs Jackson Databind 3 (see Decision 3).                    |
| Debezium outbox envelope                                         | yes | yes    | Parsed and written with Micronaut Serde (`@Serdeable` records).                                          |
| OpenTelemetry OTLP exporter 1.64                                 | yes | yes    | HTTP/protobuf with the JDK sender; the default gRPC sender needs OkHttp and the Kotlin standard library. |
| OpenFGA Java SDK 0.11.2                                          | yes | **no** | Fails to deserialize responses natively (Jackson reflection) and needs Jackson Databind.                 |
| OpenFGA over its HTTP API with Micronaut's HTTP client and Serde | yes | yes    | Created a store and model, wrote a tuple, `check` returned `allowed=true`.                               |

## Decisions

1. **OpenFGA: call the HTTP API, not the SDK.** Declarative `@Client` interface with Serde bodies;
   no Jackson, no reflection hints.
2. **OpenTelemetry: OTLP over HTTP/protobuf.** Exclude `opentelemetry-exporter-sender-okhttp`, add
   `opentelemetry-exporter-sender-jdk`, set `otel.exporter.otlp.protocol=http/protobuf`. This keeps
   `kotlin-stdlib` (banned) out. Collector endpoint port is 4318, not 4317.
3. **MCP services need an exception to the Jackson Databind ban.** The MCP server module fails to
   start without it (its schema validator and JSON mapper use Jackson 3). The spike module skips the
   enforcer; the platform parent needs a deliberate way to allow it for the two MCP services only.
   Open for the plan owner.
4. **Native build settings for the platform parent:**
   - `-H:+SharedArenaSupport` (via `META-INF/native-image/.../native-image.properties`). Without it
     Netty 4.2 prints `UnsupportedFeatureError: Arena.ofShared` when an event loop thread ends.
   - A legacy `resource-config.json` that includes `logback.xml`, `application.properties` and
     `db/migration/**`. A `reachability-metadata.json` placed next to it made the image lose
     `logback.xml` and exit at startup with no message; do not add one.
5. **Dependency convergence:** pin `lz4-java` 1.11.4 and `zstd-jni` 1.5.7-23 (without the ClickHouse
   `cloud` classifier) when Kafka and ClickHouse are used together.
6. **Datasources:** set `datasources.default.initialization-fail-timeout=-1` and gate the JDBC health
   indicator, or a service without a reachable database never starts.

## Consequences

Services with a database use `micronaut-flyway`, never the raw Flyway API. The services that talk
to ClickHouse or Kafka share one convergence block, which belongs in `platform-bom`. The spike
module is deleted once these decisions are reflected in the platform parent and the template.
