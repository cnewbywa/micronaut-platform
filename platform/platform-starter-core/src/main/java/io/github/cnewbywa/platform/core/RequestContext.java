package io.github.cnewbywa.platform.core;

import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.propagation.ThreadPropagatedContextElement;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

/**
 * What the current request is about: a correlation id for logs and the id of the caller. It follows
 * the request across the threads Micronaut hands work to, including virtual threads.
 */
public record RequestContext(String requestId)
    implements ThreadPropagatedContextElement<@Nullable String> {

  static final String MDC_KEY = "requestId";

  /** A context with a fresh request id. */
  public static RequestContext create() {
    return new RequestContext(UUID.randomUUID().toString());
  }

  /** The context of the request being handled, if there is one. */
  public static Optional<RequestContext> current() {
    return PropagatedContext.getOrEmpty().find(RequestContext.class);
  }

  /** Puts the request id in the logging context of the thread the request is running on. */
  @Override
  public @Nullable String updateThreadContext() {
    var previous = MDC.get(MDC_KEY);
    MDC.put(MDC_KEY, requestId);
    return previous;
  }

  /** Puts back what the thread had before, so pooled threads never keep a finished request's id. */
  @Override
  public void restoreThreadContext(@Nullable String previous) {
    if (previous == null) {
      MDC.remove(MDC_KEY);
    } else {
      MDC.put(MDC_KEY, previous);
    }
  }
}
