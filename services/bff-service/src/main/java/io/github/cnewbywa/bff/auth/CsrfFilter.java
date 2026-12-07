package io.github.cnewbywa.bff.auth;

import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Request forgery protection for a cookie-authenticated app. A request that changes something must
 * carry {@code X-CSRF: 1}, which another site can only send after a CORS preflight that is never
 * granted; a browser that says the request came from another site is refused as well.
 */
@ServerFilter("/**")
class CsrfFilter {

  static final String HEADER = "X-CSRF";

  private static final Set<HttpMethod> SAFE =
      Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS);

  @RequestFilter
  @Nullable MutableHttpResponse<?> check(HttpRequest<?> request) {
    if (SAFE.contains(request.getMethod())) {
      return null;
    }
    var site = request.getHeaders().get("Sec-Fetch-Site");
    var sameOrigin = site == null || "same-origin".equals(site) || "none".equals(site);
    if (sameOrigin && "1".equals(request.getHeaders().get(HEADER))) {
      return null;
    }
    return HttpResponse.status(HttpStatus.FORBIDDEN);
  }
}
