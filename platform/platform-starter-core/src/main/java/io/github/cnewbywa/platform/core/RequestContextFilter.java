package io.github.cnewbywa.platform.core;

import io.micronaut.core.propagation.MutablePropagatedContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.Filter;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ResponseFilter;
import io.micronaut.http.annotation.ServerFilter;
import java.util.regex.Pattern;

/**
 * Gives every request a correlation id: an incoming {@code X-Request-Id} that looks safe is kept,
 * otherwise a new one is made. It is echoed in the response; {@link RequestContext} puts it in the
 * logging context of every thread the request runs on.
 */
@ServerFilter(Filter.MATCH_ALL_PATTERN)
final class RequestContextFilter {

  static final String HEADER = "X-Request-Id";
  private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{8,64}");

  @RequestFilter
  void begin(HttpRequest<?> request, MutablePropagatedContext propagatedContext) {
    var incoming = request.getHeaders().get(HEADER);
    var context =
        incoming != null && SAFE.matcher(incoming).matches()
            ? new RequestContext(incoming)
            : RequestContext.create();
    request.setAttribute(HEADER, context.requestId());
    propagatedContext.add(context);
  }

  @ResponseFilter
  void end(HttpRequest<?> request, MutableHttpResponse<?> response) {
    var id = request.getAttribute(HEADER, String.class).orElse(null);
    if (id != null) {
      response.getHeaders().set(HEADER, id);
    }
  }
}
