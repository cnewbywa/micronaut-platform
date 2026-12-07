package io.github.cnewbywa.bff.auth;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.security.authentication.AuthenticationResponse;
import io.micronaut.security.oauth2.endpoint.authorization.state.State;
import io.micronaut.security.oauth2.endpoint.token.response.DefaultOpenIdAuthenticationMapper;
import io.micronaut.security.oauth2.endpoint.token.response.OpenIdAuthenticationMapper;
import io.micronaut.security.oauth2.endpoint.token.response.OpenIdClaims;
import io.micronaut.security.oauth2.endpoint.token.response.OpenIdTokenResponse;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;

/** Keeps the tokens of a sign-in in the session instead of handing any of them to the browser. */
@Singleton
@Named("keycloak")
@Replaces(DefaultOpenIdAuthenticationMapper.class)
class SessionAuthenticationMapper implements OpenIdAuthenticationMapper {

  private static final int DEFAULT_LIFETIME_SECONDS = 60;

  @Override
  public Publisher<AuthenticationResponse> createAuthenticationResponse(
      String providerName, OpenIdTokenResponse tokens, OpenIdClaims claims, @Nullable State state) {
    var attributes = new HashMap<String, Object>();
    attributes.put(
        SessionTokens.USERNAME,
        Objects.requireNonNullElse(claims.getPreferredUsername(), claims.getSubject()));
    attributes.put(SessionTokens.ACCESS_TOKEN, tokens.getAccessToken());
    var refresh = tokens.getRefreshToken();
    if (refresh != null) {
      attributes.put(SessionTokens.REFRESH_TOKEN, refresh);
    }
    var lifetime = Objects.requireNonNullElse(tokens.getExpiresIn(), DEFAULT_LIFETIME_SECONDS);
    attributes.put(SessionTokens.EXPIRES_AT, Instant.now().getEpochSecond() + lifetime);
    return Publishers.just(
        AuthenticationResponse.success(claims.getSubject(), List.of(), attributes));
  }
}
