package io.github.cnewbywa.platform.core;

import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.context.ApplicationContextConfigurer;
import io.micronaut.context.annotation.ContextConfigurer;
import io.micronaut.context.env.PropertySource;
import java.util.Map;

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

  private static final Map<String, Object> DEFAULTS =
      Map.of(
          // OTLP over HTTP: the gRPC sender would bring in kotlin-stdlib (ADR 0001).
          "otel.exporter.otlp.protocol", "http/protobuf",
          // Health checks arrive every few seconds and say nothing about the application.
          "otel.exclusions", "/health.*",
          "micronaut.metrics.export.otlp.enabled", false,
          "micronaut.metrics.export.otlp.resourceAttributes",
              "service.name=${micronaut.application.name:unknown_service}",
          // Metrics are pushed to the collector, never read from the service itself.
          "endpoints.metrics.enabled", false);

  @Override
  public void configure(ApplicationContextBuilder builder) {
    builder.propertySources(PropertySource.of("platform-telemetry", DEFAULTS, ORDER));
  }
}
