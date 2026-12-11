package io.github.cnewbywa.bff.auth;

import io.micronaut.context.annotation.Value;
import io.micronaut.core.order.Ordered;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ResponseFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.filter.ServerFilterPhase;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.filters.SecurityFilter;
import io.micronaut.session.Session;
import io.micronaut.session.http.HttpSessionFilter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a logout needs besides the framework deleting the session. First the identity provider ends
 * its own session, or the next sign-in would go through without asking for anything; with no token
 * left to do that with, the browser is sent to the provider's sign-out page. Then the logout is
 * recorded before it is answered: the framework deletes without waiting, and a request still
 * running would save the session again.
 */
@ServerFilter("/logout")
class LogoutFilter implements Ordered {

  private static final Logger LOG = LoggerFactory.getLogger(LogoutFilter.class);
  private static final String SESSION_ID = LogoutFilter.class.getName() + ".sessionId";
  private static final String SIGN_OUT_PAGE = LogoutFilter.class.getName() + ".signOutPage";

  private final EndedSessions ended;
  private final TokenClient tokens;

  private final String publicUrl;

  LogoutFilter(
      EndedSessions ended, TokenClient tokens, @Value("${bff.public-url}") String publicUrl) {
    this.ended = ended;
    this.tokens = tokens;
    this.publicUrl = publicUrl;
  }

  // After the session has been loaded and the request let through.
  @Override
  public int getOrder() {
    return ServerFilterPhase.SECURITY.after();
  }

  // The id is remembered here: the logout handler detaches the session from the request. The
  // provider comes first, so that after a failure the person is still signed in and can try again.
  // The token in the request's copy of the session will do, even if a parallel call has just
  // replaced it: any refresh token of the provider's session ends it (see TokenClient).
  @RequestFilter
  @ExecuteOn(TaskExecutors.BLOCKING)
  @Nullable MutableHttpResponse<?> begin(HttpRequest<?> request) {
    var session =
        request
            .getAttributes()
            .get(HttpSessionFilter.SESSION_ATTRIBUTE, Session.class)
            .orElse(null);
    if (session == null) {
      // It may only have expired here: the provider's session can outlive it.
      return toSignOutPage(request);
    }
    request.setAttribute(SESSION_ID, session.getId());
    var refresh =
        session
            .get(SecurityFilter.AUTHENTICATION.toString(), Authentication.class)
            .map(a -> SessionTokens.text(a, SessionTokens.REFRESH_TOKEN))
            .orElse(null);
    if (refresh == null) {
      return toSignOutPage(request);
    }
    try {
      tokens.endSession(refresh);
    } catch (TokenException e) {
      LOG.warn("Could not end the session at the identity provider", e);
      return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE);
    }
    return null;
  }

  private @Nullable MutableHttpResponse<?> toSignOutPage(HttpRequest<?> request) {
    try {
      request.setAttribute(SIGN_OUT_PAGE, tokens.signOutPage(publicUrl + "/"));
      return null;
    } catch (TokenException e) {
      LOG.warn("Could not find the identity provider's sign-out page", e);
      return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE);
    }
  }

  @ResponseFilter
  CompletionStage<MutableHttpResponse<?>> record(
      HttpRequest<?> request, MutableHttpResponse<?> response) {
    var id = request.getAttribute(SESSION_ID, String.class).orElse(null);
    if (response.code() >= HttpStatus.BAD_REQUEST.getCode()) {
      return CompletableFuture.completedFuture(response);
    }
    if (id == null) {
      return CompletableFuture.completedFuture(answer(request, response));
    }
    return ended
        .end(id)
        .handle((done, failure) -> {
          if (failure == null) {
            return answer(request, response);
          }
          // Not a success: the person must not believe they are signed out.
          LOG.warn("Could not record the logout", failure);
          return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE);
        });
  }

  private static MutableHttpResponse<?> answer(
      HttpRequest<?> request, MutableHttpResponse<?> response) {
    var page = request.getAttribute(SIGN_OUT_PAGE, String.class).orElse(null);
    if (page == null) {
      return response;
    }
    response.getHeaders().remove(HttpHeaders.LOCATION);
    return response.status(HttpStatus.OK).body(new SignedOut(page));
  }
}
