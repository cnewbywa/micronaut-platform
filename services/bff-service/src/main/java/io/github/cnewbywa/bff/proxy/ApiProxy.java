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
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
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

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  private final Map<String, Target> targets;
  private final ServiceTokens tokens;

  ApiProxy(List<Target> targets, ServiceTokens tokens) {
    this.targets = targets.stream().collect(Collectors.toMap(Target::getName, Function.identity()));
    this.tokens = tokens;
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
      @Body byte @Nullable [] body,
      Session session,
      Authentication authentication) {
    return forward(service, request, body, session, authentication);
  }

  @Put("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> put(
      String service,
      HttpRequest<?> request,
      @Body byte @Nullable [] body,
      Session session,
      Authentication authentication) {
    return forward(service, request, body, session, authentication);
  }

  @Patch("/{service}/{+path}")
  @Consumes(MediaType.ALL)
  HttpResponse<byte[]> patch(
      String service,
      HttpRequest<?> request,
      @Body byte @Nullable [] body,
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
    var uri = destination(target.getUrl(), request.getUri());
    String token;
    try {
      token = tokens.forAudience(session, authentication, target.getAudience());
    } catch (TokenException e) {
      throw new HttpStatusException(HttpStatus.UNAUTHORIZED, "Please sign in again.");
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
    try {
      var answer =
          http.send(outgoing.build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
      MutableHttpResponse<byte[]> response = HttpResponse.status(answer.statusCode(), "");
      answer.headers().firstValue("Content-Type").ifPresent(response::contentType);
      return response.body(answer.body());
    } catch (IOException e) {
      throw new HttpStatusException(HttpStatus.BAD_GATEWAY, "The service did not answer.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new HttpStatusException(HttpStatus.BAD_GATEWAY, "The call was interrupted.");
    }
  }

  /**
   * The same path and query on the target; dot segments could leave the API, so they are refused.
   */
  private static URI destination(String base, URI requested) {
    var path = requested.getRawPath();
    var decoded = requested.getPath();
    for (var segment : decoded.split("/", -1)) {
      if (".".equals(segment) || "..".equals(segment)) {
        throw new HttpStatusException(HttpStatus.BAD_REQUEST, "Bad path.");
      }
    }
    var query = requested.getRawQuery();
    return URI.create(base + path + (query == null ? "" : "?" + query));
  }

  @PreDestroy
  void close() {
    http.close();
  }
}
