package io.github.cnewbywa.platform.core;

import io.micronaut.tracing.opentelemetry.OpenTelemetryBuilderCustomizer;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdkBuilder;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import jakarta.inject.Singleton;

/**
 * Keeps query strings out of traces: they can hold sign-in codes, search words and other things
 * that must not be copied to the collector.
 */
@Singleton
final class QueryRedaction implements OpenTelemetryBuilderCustomizer, SpanProcessor {

  private static final AttributeKey<String> QUERY = AttributeKey.stringKey("url.query");
  private static final AttributeKey<String> FULL = AttributeKey.stringKey("url.full");
  private static final String REDACTED = "REDACTED";

  @Override
  public void configure(AutoConfiguredOpenTelemetrySdkBuilder builder) {
    builder.addTracerProviderCustomizer((provider, config) -> provider.addSpanProcessor(this));
  }

  @Override
  public void onStart(Context parentContext, ReadWriteSpan span) {
    if (span.getAttribute(QUERY) != null) {
      span.setAttribute(QUERY, REDACTED);
    }
    var url = span.getAttribute(FULL);
    if (url != null && url.indexOf('?') >= 0) {
      span.setAttribute(FULL, url.substring(0, url.indexOf('?') + 1) + REDACTED);
    }
  }

  @Override
  public boolean isStartRequired() {
    return true;
  }

  @Override
  public void onEnd(ReadableSpan span) {
    // Nothing to do: the attributes are set when the span starts.
  }

  @Override
  public boolean isEndRequired() {
    return false;
  }
}
