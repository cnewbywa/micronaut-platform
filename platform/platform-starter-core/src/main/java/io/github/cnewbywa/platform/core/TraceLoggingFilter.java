package io.github.cnewbywa.platform.core;

import io.micronaut.core.order.Ordered;
import io.micronaut.core.propagation.MutablePropagatedContext;
import io.micronaut.core.propagation.ThreadPropagatedContextElement;
import io.micronaut.http.annotation.Filter;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.filter.ServerFilterPhase;
import io.opentelemetry.api.trace.Span;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

/**
 * Puts the id of the request's trace in the logging context, so that a log line can be found from a
 * trace and the other way round. Runs just after tracing has started the request's span.
 */
@ServerFilter(Filter.MATCH_ALL_PATTERN)
final class TraceLoggingFilter implements Ordered {

  static final String MDC_KEY = "traceId";

  @Override
  public int getOrder() {
    return ServerFilterPhase.TRACING.after();
  }

  @RequestFilter
  void begin(MutablePropagatedContext propagatedContext) {
    var span = Span.current().getSpanContext();
    if (span.isValid()) {
      propagatedContext.add(new TraceId(span.getTraceId()));
    }
  }

  private record TraceId(String value) implements ThreadPropagatedContextElement<@Nullable String> {

    @Override
    public @Nullable String updateThreadContext() {
      var previous = MDC.get(MDC_KEY);
      MDC.put(MDC_KEY, value);
      return previous;
    }

    @Override
    public void restoreThreadContext(@Nullable String previous) {
      if (previous == null) {
        MDC.remove(MDC_KEY);
      } else {
        MDC.put(MDC_KEY, previous);
      }
    }
  }
}
