package io.github.cnewbywa.bff.proxy;

import io.github.cnewbywa.bff.auth.ServiceTokens;
import io.github.cnewbywa.bff.auth.TokenException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Consumes;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Patch;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.Put;
import io.micronaut.http.exceptions.HttpStatusException;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.rules.SecurityRule;
import io.micronaut.session.Session;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.Context;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Forwards {@code /api/<service>/...} to that service with a token meant for it. The browser's
 * cookie and any Authorization header it sends are never forwarded.
 */
@Controller("/api")
@Secured(SecurityRule.IS_AUTHENTICATED)
@ExecuteOn(TaskExecutors.BLOCKING)
class ApiProxy {

  private static final Duration TIMEOUT = Duration.ofSeconds(30);
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final String PATH = "[A-Za-z0-9._~!$&'()*+,;=:@%/-]*";
  private static final String QUERY = "[A-Za-z0-9._~!$&'()*+,;=:@%/?-]*";

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
  private final Map<String, Target> targets;
  private final ServiceTokens tokens;
  private final OpenTelemetry telemetry;

  ApiProxy(List<Target> targets, ServiceTokens tokens, OpenTelemetry telemetry) {
    this.targets = targets.stream().collect(Collectors.toMap(Target::getName, Function.identity()));
    this.tokens = tokens;
    this.telemetry = telemetry;
  }

  @Get("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> get(
      String service, HttpRequest<?> request, Session session, Authentication authentication) {
    return forward(service, request, null, session, authentication);
  }

  @Delete("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> delete(
      String service, HttpRequest<?> request, Session session, Authentication authentication) {
    return forward(service, request, null, session, authentication);
  }

  @Post("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> post(
      String service,
      HttpRequest<?> request,
      @Body @jakarta.annotation.Nullable byte[] body,
      Session session,
      Authentication authentication) {
    return forward(service, request, body, session, authentication);
  }

  @Put("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> put(
      String service,
      HttpRequest<?> request,
      @Body @jakarta.annotation.Nullable byte[] body,
      Session session,
      Authentication authentication) {
    return forward(service, request, body, session, authentication);
  }

  @Patch("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> patch(
      String service,
      HttpRequest<?> request,
      @Body @jakarta.annotation.Nullable byte[] body,
      Session session,
      Authentication authentication) {
    return forward(service, request, body, session, authentication);
  }

  private HttpResponse<byte[]> forward(
      String service,
      HttpRequest<?> request,
      byte @Nullable [] body,
      Session session,
      Authentication authentication) {
    var target = targets.get(service);
    if (target == null || target.getUrl() == null || target.getAudience() == null) {
      throw new HttpStatusException(HttpStatus.NOT_FOUND, "No such API.");
    }
    var uri = destination(target.getUrl(), target.getName(), request.getUri());
    String token;
    try {
      token = tokens.forAudience(session, authentication, target.getAudience());
    } catch (TokenException e) {
      throw failure(e);
    }
    var outgoing =
        java.net.http.HttpRequest.newBuilder(uri)
            .timeout(TIMEOUT)
            .header("Authorization", "Bearer " + token)
            .method(
                request.getMethodName(),
                body == null
                    ? java.net.http.HttpRequest.BodyPublishers.noBody()
                    : java.net.http.HttpRequest.BodyPublishers.ofByteArray(body));
    for (var header : List.of("Content-Type", "Accept", "Accept-Language", "X-Request-Id")) {
      var value = request.getHeaders().get(header);
      if (value != null) {
        outgoing.header(header, value);
      }
    }
    // This client is not instrumented: say here which trace the call belongs to. The browser's own
    // trace headers are not among those copied above.
    telemetry
        .getPropagators()
        .getTextMapPropagator()
        .inject(Context.current(), outgoing, java.net.http.HttpRequest.Builder::setHeader);
    try {
      var answer =
          http.send(outgoing.build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
      MutableHttpResponse<byte[]> response = HttpResponse.status(answer.statusCode(), "");
      answer.headers().firstValue("Content-Type").ifPresent(response::contentType);
      // The answer is served from the origin that holds the session cookie: a browser must never
      // run what a backend sends. Anything but JSON is offered as a download.
      response.header("X-Content-Type-Options", "nosniff");
      if (!isJson(answer.headers().firstValue("Content-Type").orElse(""))) {
        response.header("Content-Disposition", "attachment");
      }
      return response.body(answer.body());
    } catch (IOException e) {
      throw new HttpStatusException(HttpStatus.BAD_GATEWAY, "The service did not answer.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new HttpStatusException(HttpStatus.BAD_GATEWAY, "The call was interrupted.");
    }
  }

  private static boolean isJson(String contentType) {
    var type = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
    return "application/json".equals(type)
        || (type.startsWith("application/") && type.endsWith("+json"));
  }

  /** Only a session that cannot continue asks for a new sign-in; provider trouble does not. */
  private static HttpStatusException failure(TokenException e) {
    return switch (e.reason()) {
      case SIGN_IN_AGAIN ->
          new HttpStatusException(HttpStatus.UNAUTHORIZED, "Please sign in again.");
      case REFUSED ->
          new HttpStatusException(HttpStatus.BAD_GATEWAY, "The sign-in service refused the call.");
      case UNAVAILABLE ->
          new HttpStatusException(
              HttpStatus.SERVICE_UNAVAILABLE, "The sign-in service is not available.");
    };
  }

  /**
   * The same path and query on the target. The address comes from configuration only; what the
   * browser chose must be plain URL characters, and dot segments, which could leave the API, are
   * refused.
   */
  private static URI destination(String base, String service, URI requested) {
    var prefix = "/api/" + service + "/";
    var path = requested.getRawPath();
    var query = requested.getRawQuery();
    if (!path.startsWith(prefix) || (query != null && !query.matches(QUERY))) {
      throw new HttpStatusException(HttpStatus.BAD_REQUEST, "Bad path.");
    }
    var rest = path.substring(prefix.length());
    if (!rest.matches(PATH) || hasDotSegment(requested.getPath())) {
      throw new HttpStatusException(HttpStatus.BAD_REQUEST, "Bad path.");
    }
    return URI.create(base + prefix + rest + (query == null ? "" : "?" + query));
  }

  private static boolean hasDotSegment(String decodedPath) {
    for (var segment : decodedPath.split("/", -1)) {
      if (".".equals(segment) || "..".equals(segment)) {
        return true;
      }
    }
    return false;
  }

  @PreDestroy
  void close() {
    http.close();
  }
}
