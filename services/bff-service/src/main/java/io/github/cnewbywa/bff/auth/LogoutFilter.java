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
import io.micronaut.session.http.HttpSessionFilter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Records a logout before it is answered. The framework only deletes the session, without waiting,
 * and a request still running would save it again.
 */
@ServerFilter("/logout")
class LogoutFilter implements Ordered {

  private static final Logger LOG = LoggerFactory.getLogger(LogoutFilter.class);
  private static final String SESSION_ID = LogoutFilter.class.getName() + ".sessionId";

  private final EndedSessions ended;

  LogoutFilter(EndedSessions ended) {
    this.ended = ended;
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
  CompletionStage<MutableHttpResponse<?>> record(
      HttpRequest<?> request, MutableHttpResponse<?> response) {
    var id = request.getAttribute(SESSION_ID, String.class).orElse(null);
    if (id == null || response.code() >= HttpStatus.BAD_REQUEST.getCode()) {
      return CompletableFuture.completedFuture(response);
    }
    return ended
        .end(id)
        .handle((done, failure) -> {
          if (failure == null) {
            return response;
          }
          // Not a success: the person must not believe they are signed out.
          LOG.warn("Could not record the logout", failure);
          return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE);
        });
  }
}
