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
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Calls Keycloak's token endpoint: refresh and token exchange (RFC 8693). */
@Singleton
class TokenClient {

  private static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  private final ObjectMapper mapper;
  private final String issuer;
  private final String clientId;
  private final String clientSecret;
  private volatile @Nullable URI endpoint;

  TokenClient(
      ObjectMapper mapper,
      @Value("${micronaut.security.oauth2.clients.keycloak.openid.issuer}") String issuer,
      @Value("${micronaut.security.oauth2.clients.keycloak.client-id}") String clientId,
      @Value("${micronaut.security.oauth2.clients.keycloak.client-secret}") String clientSecret) {
    this.mapper = mapper;
    this.issuer = issuer;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
  }

  TokenResponse refresh(String refreshToken) {
    return post(Map.of("grant_type", "refresh_token", "refresh_token", refreshToken));
  }

  /** A token for one target service only, in exchange for the person's own. */
  TokenResponse exchange(String accessToken, String audience) {
    return post(
        Map.of(
            "grant_type", "urn:ietf:params:oauth:grant-type:token-exchange",
            "subject_token", accessToken,
            "subject_token_type", ACCESS_TOKEN_TYPE,
            "requested_token_type", ACCESS_TOKEN_TYPE,
            "audience", audience));
  }

  private TokenResponse post(Map<String, String> grant) {
    var form = new LinkedHashMap<>(grant);
    form.put("client_id", clientId);
    form.put("client_secret", clientSecret);
    var body =
        form.entrySet().stream()
            .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
            .collect(Collectors.joining("&"));
    var request =
        HttpRequest.newBuilder(tokenEndpoint())
            .timeout(TIMEOUT)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return read(request, TokenResponse.class);
  }

  private URI tokenEndpoint() {
    var known = endpoint;
    if (known == null) {
      var request =
          HttpRequest.newBuilder(URI.create(issuer + "/.well-known/openid-configuration"))
              .timeout(TIMEOUT)
              .build();
      known = URI.create(read(request, Discovery.class).tokenEndpoint());
      endpoint = known;
    }
    return known;
  }

  private <T> T read(HttpRequest request, Class<T> type) {
    try {
      var response = http.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        // The body of an error holds no token, but may echo input: log the status only.
        throw new TokenException("the identity provider answered " + response.statusCode());
      }
      return Objects.requireNonNull(mapper.readValue(response.body(), type));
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
