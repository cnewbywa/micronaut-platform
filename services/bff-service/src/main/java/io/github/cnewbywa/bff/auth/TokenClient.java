package io.github.cnewbywa.bff.auth;

import io.micronaut.context.annotation.Value;
import io.micronaut.serde.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Calls Keycloak: token refresh, token exchange (RFC 8693) and the end of a session. */
@Singleton
class TokenClient {

  private static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private static final Logger LOG = LoggerFactory.getLogger(TokenClient.class);

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  private final ObjectMapper mapper;
  private final String issuer;
  private final String clientId;
  private final String clientSecret;
  private final String appAudience;
  private volatile @Nullable Discovery discovered;

  TokenClient(
      ObjectMapper mapper,
      @Value("${micronaut.security.oauth2.clients.keycloak.openid.issuer}") String issuer,
      @Value("${micronaut.security.oauth2.clients.keycloak.client-id}") String clientId,
      @Value("${micronaut.security.oauth2.clients.keycloak.client-secret}") String clientSecret,
      @Value("${bff.app-audience:platform}") String appAudience) {
    this.mapper = mapper;
    this.issuer = issuer;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.appAudience = appAudience;
  }

  TokenResponse refresh(String refreshToken) {
    // A 400 to a refresh means the grant itself is no good any more (invalid_grant).
    return post(
        Map.of("grant_type", "refresh_token", "refresh_token", refreshToken),
        TokenException.Reason.SIGN_IN_AGAIN);
  }

  /**
   * A token for one target service and for the app, in exchange for the person's own. The app's
   * audience brings the person's roles in the app ({@code resource_access.<app>.roles}).
   */
  TokenResponse exchange(String accessToken, String audience) {
    return post(
        Map.of(
            "grant_type", "urn:ietf:params:oauth:grant-type:token-exchange",
            "subject_token", accessToken,
            "subject_token_type", ACCESS_TOKEN_TYPE,
            "requested_token_type", ACCESS_TOKEN_TYPE,
            "audience", audience),
        TokenException.Reason.REFUSED,
        List.of(appAudience));
  }

  /**
   * Ends the person's session at the provider, so that the next sign-in asks for them again.
   * Keycloak accepts any refresh token of the session, also a spent or expired one (the realm must
   * keep allowing reuse), and answers success when the session is already gone.
   */
  void endSession(String refreshToken) {
    var endpoint = URI.create(endSessionEndpoint());
    var response = send(form(endpoint, Map.of("refresh_token", refreshToken)));
    var status = response.statusCode();
    if (status == 200 || status == 204) {
      return;
    }
    if (status == 400 && "invalid_grant".equals(errorCode(response.body()))) {
      // The provider does not know the token: trying again could not end anything.
      LOG.warn("The identity provider did not recognise the session it was asked to end");
      return;
    }
    throw new TokenException(
        TokenException.Reason.UNAVAILABLE, "the identity provider answered " + status);
  }

  /**
   * The provider's own sign-out page, for when there is no token to end its session with. The
   * browser carries the provider's cookie there, and the provider asks the person to confirm.
   */
  String signOutPage(String returnTo) {
    return endSessionEndpoint()
        + "?client_id="
        + encode(clientId)
        + "&post_logout_redirect_uri="
        + encode(returnTo);
  }

  private String endSessionEndpoint() {
    var endpoint = discovery().endSessionEndpoint();
    if (endpoint == null) {
      throw new TokenException(
          TokenException.Reason.UNAVAILABLE, "the identity provider names no end_session_endpoint");
    }
    return endpoint;
  }

  private @Nullable String errorCode(String body) {
    try {
      var answer = mapper.readValue(body, ErrorResponse.class);
      return answer == null ? null : answer.error();
    } catch (IOException notJson) {
      return null;
    }
  }

  private TokenResponse post(Map<String, String> grant, TokenException.Reason onBadRequest) {
    return post(grant, onBadRequest, List.of());
  }

  private TokenResponse post(
      Map<String, String> grant,
      TokenException.Reason onBadRequest,
      List<String> furtherAudiences) {
    var request = form(URI.create(discovery().tokenEndpoint()), grant, furtherAudiences);
    return read(request, TokenResponse.class, onBadRequest);
  }

  /** A request this client authenticates itself in. */
  private HttpRequest form(URI target, Map<String, String> values) {
    return form(target, values, List.of());
  }

  private HttpRequest form(URI target, Map<String, String> values, List<String> furtherAudiences) {
    var form = new LinkedHashMap<>(values);
    form.put("client_id", clientId);
    form.put("client_secret", clientSecret);
    var body =
        Stream.concat(
                form.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue())),
                furtherAudiences.stream().map(a -> "audience=" + encode(a)))
            .collect(Collectors.joining("&"));
    return HttpRequest.newBuilder(target)
        .timeout(TIMEOUT)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build();
  }

  private Discovery discovery() {
    var known = discovered;
    if (known == null) {
      var request =
          HttpRequest.newBuilder(URI.create(issuer + "/.well-known/openid-configuration"))
              .timeout(TIMEOUT)
              .build();
      known = read(request, Discovery.class, TokenException.Reason.UNAVAILABLE);
      discovered = known;
    }
    return known;
  }

  private <T> T read(HttpRequest request, Class<T> type, TokenException.Reason onBadRequest) {
    var response = send(request);
    try {
      var status = response.statusCode();
      if (status != 200) {
        // The body of an error holds no token, but may echo input: report the status only.
        var refused = status == 400 ? onBadRequest : TokenException.Reason.REFUSED;
        var reason = status >= 500 ? TokenException.Reason.UNAVAILABLE : refused;
        throw new TokenException(reason, "the identity provider answered " + status);
      }
      return Objects.requireNonNull(mapper.readValue(response.body(), type));
    } catch (IOException e) {
      throw new TokenException("the identity provider's answer could not be read", e);
    }
  }

  private HttpResponse<String> send(HttpRequest request) {
    try {
      return http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new TokenException("the identity provider could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TokenException("interrupted while calling the identity provider", e);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  @PreDestroy
  void close() {
    http.close();
  }
}
