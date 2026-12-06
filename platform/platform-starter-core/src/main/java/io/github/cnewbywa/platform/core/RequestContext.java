package io.github.cnewbywa.platform.core;

import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.propagation.PropagatedContextElement;
import java.util.Optional;
import java.util.UUID;

/**
 * What the current request is about: a correlation id for logs and the id of the caller. It follows
 * the request across the threads Micronaut hands work to, including virtual threads.
 */
public record RequestContext(String requestId) implements PropagatedContextElement {

  /** A context with a fresh request id. */
  public static RequestContext create() {
    return new RequestContext(UUID.randomUUID().toString());
  }

  /** The context of the request being handled, if there is one. */
  public static Optional<RequestContext> current() {
    return PropagatedContext.getOrEmpty().find(RequestContext.class);
  }
}
