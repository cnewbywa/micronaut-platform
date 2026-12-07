package io.github.cnewbywa.platform.core;

import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.context.ApplicationContextConfigurer;
import io.micronaut.context.annotation.ContextConfigurer;
import io.micronaut.context.env.PropertySource;
import java.util.Arrays;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Every service is instrumented, but nothing leaves it until a collector is configured:
 *
 * <ul>
 *   <li>traces: {@code OTEL_TRACES_EXPORTER=otlp}
 *   <li>metrics: {@code MICRONAUT_METRICS_EXPORT_OTLP_ENABLED=true}
 *   <li>both: {@code OTEL_EXPORTER_OTLP_ENDPOINT}, the collector's HTTP address (port 4318)
 * </ul>
 *
 * <p>These are defaults only; a service's own configuration and the environment win.
 */
@ContextConfigurer
public final class TelemetryDefaults implements ApplicationContextConfigurer {

  /** Below every other property source, so that anything else overrides these. */
  private static final int ORDER = -1000;

  @Override
  public void configure(ApplicationContextBuilder builder) {
    builder.propertySources(
        PropertySource.of(
            "platform-telemetry", defaults(System.getenv("OTEL_RESOURCE_ATTRIBUTES")), ORDER));
  }

  private static Map<String, Object> defaults(@Nullable String resourceAttributes) {
    return Map.of(
        // OTLP over HTTP: the gRPC sender would bring in kotlin-stdlib (ADR 0001).
        "otel.exporter.otlp.protocol",
        "http/protobuf",
        // Only the trace itself travels between services; "baggage" would carry a caller's values.
        "otel.propagators",
        "tracecontext",
        // Health checks arrive every few seconds and say nothing about the application.
        "otel.exclusions",
        "/health.*",
        "micronaut.metrics.export.otlp.enabled",
        false,
        "micronaut.metrics.export.otlp.resourceAttributes",
        metricsResource(resourceAttributes),
        // Metrics are pushed to the collector, never read from the service itself.
        "endpoints.metrics.enabled",
        false);
  }

  /**
   * The service's name, and what the environment says about it. Setting this property stops
   * Micrometer from reading {@code OTEL_RESOURCE_ATTRIBUTES} itself, which traces still do.
   */
  static String metricsResource(@Nullable String fromEnvironment) {
    var name = "service.name=${micronaut.application.name:unknown_service}";
    if (fromEnvironment == null || fromEnvironment.isBlank()) {
      return name;
    }
    var named =
        Arrays.stream(fromEnvironment.split(",", -1))
            .anyMatch(entry -> entry.strip().startsWith("service.name="));
    return named ? fromEnvironment : name + "," + fromEnvironment;
  }
}
