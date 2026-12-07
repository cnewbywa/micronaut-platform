# 1. Native-image spike on the risky libraries

Status: accepted (phase 1). The spike code is kept, unmerged, on the branch `spike/native-libs` (commit `c7e30a4`); it is not part of `main`.

## Context

Every service must pass the native build. The plans name the libraries most likely to break it. This
spike exercises each one the way a service will, on the JVM and as a native binary, against real
infrastructure (measured by hand on 6 December 2026): PostgreSQL 18.7 (Compose), Kafka 4.4.0, ClickHouse 26.8, OpenFGA 1.23.0.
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
3. **Jackson Databind is banned only as a direct dependency.** The MCP server module fails to start
   without it, and so does Flyway (its configuration copy needs Databind 3; the spike first looked as
   if Flyway ran without it only because the MCP module had already brought it in), so it may come in transitively (the plans were updated to say so). The Enforcer rule
   now sits beside the Reactor rule with `searchTransitive=false`; `kotlin-stdlib` stays banned
   transitively.
4. **Native build settings for the platform parent:**
   - `-H:+SharedArenaSupport` (via `META-INF/native-image/.../native-image.properties`). Without it
     Netty 4.2 prints `UnsupportedFeatureError: Arena.ofShared` when an event loop thread ends, and
     the BFF did not exit on SIGTERM. Applied in `platform-starter-core`.
   - A legacy `resource-config.json` that includes `logback.xml`, `application.properties` and
     `db/migration/**`. A `reachability-metadata.json` placed next to it made the image lose
     `logback.xml` and exit at startup with no message; do not add one. (The core starter keeps its own `resource-config.json`, in its own folder, listing
     `logback.xml` and `platform-logback.xml`; JSON logging also needs a reflection entry for logback's
     `JsonEncoder`. Without those the native binary logs nothing.)
   - `micronaut-flyway` registers migrations for the native image from the build-time system
     property `flyway.locations` only (default `classpath:db/migration`); the per-datasource
     `locations` setting is not read, so a location left out is silently missing at runtime
     ("Unable to scan location"). The data starter sets
     `-Dflyway.locations=classpath:db/platform,classpath:db/migration` in its `native-image.properties`.
5. **Dependency convergence:** pin `lz4-java` 1.11.4 and `zstd-jni` 1.5.7-23 (without the ClickHouse
   `cloud` classifier) when Kafka and ClickHouse are used together.
6. **Datasources:** the spike had no migrations, so a datasource could start without a database if
   `datasources.default.initialization-fail-timeout=-1` was set and the JDBC health indicator was
   gated. A service that runs Flyway at startup (every service with a database) cannot start without
   one, so it keeps the default: it fails to start and the orchestrator restarts it. Do not set the
   timeout for those services.
7. **Platform and service migrations share one history table.** Platform migrations are `V0.x`
   (the outbox is `V0.1`), service migrations start at `V1`. A platform migration added later is
   lower than versions an existing database has already applied, so services set
   `flyway.datasources.default.out-of-order=true`. Every service lists `classpath:db/platform`
   before its own location; the outbox writer says so when the table is missing.

## Consequences

Services with a database use `micronaut-flyway`, never the raw Flyway API. Services that talk to
both Kafka and ClickHouse get the `lz4-java` and `zstd-jni` versions from `platform-bom`.

The spike put a Postgres datasource, ClickHouse access and an MCP endpoint in one module only to
test libraries. Do not copy that: app-mcp never touches a database and reporting-mcp is read-only at
the database, so each MCP service keeps its own, narrower dependencies.
