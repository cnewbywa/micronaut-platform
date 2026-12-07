package io.github.cnewbywa.bff;

import io.micronaut.tracing.opentelemetry.OpenTelemetryBuilderCustomizer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdkBuilder;
import jakarta.inject.Singleton;
import java.util.Collection;
import org.jspecify.annotations.Nullable;

/**
 * The BFF faces the browser, so a trace starts here: trace headers that arrive are ignored, or a
 * caller could choose the trace id and switch sampling off. Outgoing calls still carry the trace.
 */
@Singleton
final class EdgeTracing implements OpenTelemetryBuilderCustomizer {

  @Override
  public void configure(AutoConfiguredOpenTelemetrySdkBuilder builder) {
    builder.addPropagatorCustomizer((propagator, config) -> new OutboundOnly(propagator));
  }

  private record OutboundOnly(TextMapPropagator delegate) implements TextMapPropagator {

    @Override
    public Collection<String> fields() {
      return delegate.fields();
    }

    @Override
    public <C> void inject(Context context, @Nullable C carrier, TextMapSetter<C> setter) {
      delegate.inject(context, carrier, setter);
    }

    @Override
    public <C> Context extract(Context context, @Nullable C carrier, TextMapGetter<C> getter) {
      return context;
    }
  }
}
