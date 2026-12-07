package io.github.cnewbywa.bff.auth;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.http.HttpRequest;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.filters.AuthenticationFetcher;
import io.micronaut.security.filters.SecurityFilter;
import io.micronaut.security.session.SessionAuthenticationFetcher;
import io.micronaut.session.Session;
import io.micronaut.session.http.HttpSessionFilter;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;

/** Who a request's session belongs to: nobody, once it has been logged out of. */
@Singleton
@Replaces(SessionAuthenticationFetcher.class)
class SessionIdentity implements AuthenticationFetcher<HttpRequest<?>> {

  private final EndedSessions ended;

  SessionIdentity(EndedSessions ended) {
    this.ended = ended;
  }

  @Override
  public int getOrder() {
    return SessionAuthenticationFetcher.ORDER;
  }

  // If the store can not tell, nobody is let in.
  @Override
  public Publisher<Authentication> fetchAuthentication(HttpRequest<?> request) {
    var session =
        request
            .getAttributes()
            .get(HttpSessionFilter.SESSION_ATTRIBUTE, Session.class)
            .orElse(null);
    if (session == null) {
      return Publishers.empty();
    }
    var identity =
        ended
            .isEnded(session.getId())
            .thenApply(gone -> {
              if (gone) {
                // Off the request as well, so that it is not saved again.
                request.getAttributes().remove(HttpSessionFilter.SESSION_ATTRIBUTE);
                return null;
              }
              return session
                  .get(SecurityFilter.AUTHENTICATION.toString(), Authentication.class)
                  .orElse(null);
            })
            .toCompletableFuture();
    return Publishers.fromCompletableFuture(identity);
  }
}
