package io.github.cnewbywa.platform.core;

import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.context.ApplicationContextConfigurer;
import io.micronaut.context.annotation.ContextConfigurer;
import io.micronaut.context.env.PropertySource;
import java.util.ArrayList;
import java.util.HashMap;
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
 * <p>Set these as environment variables: as configuration properties the endpoint applies to traces
 * only.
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
            "platform-telemetry",
            defaults(System.getenv("OTEL_SERVICE_NAME"), System.getenv("OTEL_RESOURCE_ATTRIBUTES")),
            ORDER));
  }

  static Map<String, Object> defaults(
      @Nullable String serviceName, @Nullable String resourceAttributes) {
    var attributes = new ArrayList<String>();
    var named = serviceName == null || serviceName.isBlank() ? null : serviceName.strip();
    var fromAttributes = (String) null;
    if (resourceAttributes != null) {
      for (var entry : resourceAttributes.split(",", -1)) {
        var pair = entry.split("=", 2);
        if (pair.length == 2 && "service.name".equals(pair[0].strip())) {
          fromAttributes = pair[1].strip();
        } else if (!entry.isBlank()) {
          attributes.add(entry.strip());
        }
      }
    }
    // Traces and metrics must agree on the name: OTEL_SERVICE_NAME first, then the attributes,
    // then the application's own name.
    var chosen = named != null ? named : fromAttributes;
    attributes.add(
        0,
        "service.name="
            + (chosen != null ? chosen : "${micronaut.application.name:unknown_service}"));

    var defaults = new HashMap<String, Object>();
    // OTLP over HTTP: the gRPC sender would bring in kotlin-stdlib (ADR 0001).
    defaults.put("otel.exporter.otlp.protocol", "http/protobuf");
    // Only the trace itself travels between services; "baggage" would carry a caller's values.
    defaults.put("otel.propagators", "tracecontext");
    // Health checks arrive every few seconds and say nothing about the application.
    defaults.put("otel.exclusions", "/health.*");
    if (chosen != null) {
      defaults.put("otel.service.name", chosen);
    }
    defaults.put("micronaut.metrics.export.otlp.enabled", false);
    // Setting this stops Micrometer from reading OTEL_RESOURCE_ATTRIBUTES itself.
    defaults.put("micronaut.metrics.export.otlp.resourceAttributes", String.join(",", attributes));
    // Metrics are pushed to the collector, never read from the service itself.
    defaults.put("endpoints.metrics.enabled", false);
    return defaults;
  }
}
