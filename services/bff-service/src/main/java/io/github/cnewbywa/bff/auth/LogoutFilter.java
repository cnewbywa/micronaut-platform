package io.github.cnewbywa.bff.auth;

import io.micronaut.core.order.Ordered;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ResponseFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.filter.ServerFilterPhase;
import io.micronaut.session.Session;
import io.micronaut.session.SessionStore;
import io.micronaut.session.http.HttpSessionFilter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the answer to a logout until the session is gone from the store. The framework starts the
 * deletion but does not wait for it, so the old cookie would still work for a moment, and for as
 * long as the session lives if the deletion failed.
 */
@ServerFilter("/logout")
class LogoutFilter implements Ordered {

  private static final Logger LOG = LoggerFactory.getLogger(LogoutFilter.class);
  private static final String SESSION_ID = LogoutFilter.class.getName() + ".sessionId";
  private static final long STORE_SECONDS = 5;

  private final SessionStore<Session> sessions;

  LogoutFilter(SessionStore<Session> sessions) {
    this.sessions = sessions;
  }

  // After the session has been loaded and the request let through.
  @Override
  public int getOrder() {
    return ServerFilterPhase.SECURITY.after();
  }

  // Remembered here: the logout handler detaches the session from the request.
  @RequestFilter
  void remember(HttpRequest<?> request) {
    request
        .getAttributes()
        .get(HttpSessionFilter.SESSION_ATTRIBUTE, Session.class)
        .ifPresent(session -> request.setAttribute(SESSION_ID, session.getId()));
  }

  @ResponseFilter
  CompletionStage<MutableHttpResponse<?>> awaitDeletion(
      HttpRequest<?> request, MutableHttpResponse<?> response) {
    var id = request.getAttribute(SESSION_ID, String.class).orElse(null);
    if (id == null || response.code() >= HttpStatus.BAD_REQUEST.getCode()) {
      return CompletableFuture.completedFuture(response);
    }
    // Deleting again is harmless, and its completion means the session is gone.
    return sessions
        .deleteSession(id)
        .orTimeout(STORE_SECONDS, TimeUnit.SECONDS)
        .handle((deleted, failure) -> {
          if (failure == null) {
            return response;
          }
          // Not a success: the person must not believe they are signed out.
          LOG.warn("Could not delete the session on logout", failure);
          return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE);
        });
  }
}
