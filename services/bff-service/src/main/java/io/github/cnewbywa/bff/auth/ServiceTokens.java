package io.github.cnewbywa.bff.auth;

import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.filters.SecurityFilter;
import io.micronaut.session.Session;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.HashMap;

/**
 * The token to call one service with: the person's access token (refreshed when it is about to
 * expire) exchanged for one whose audience is only that service.
 */
@Singleton
public class ServiceTokens {

  private static final long EARLY_SECONDS = 30;

  private final TokenClient tokens;

  ServiceTokens(TokenClient tokens) {
    this.tokens = tokens;
  }

  public String forAudience(Session session, Authentication authentication, String audience) {
    var current = fresh(session, authentication);
    var access = SessionTokens.text(current, SessionTokens.ACCESS_TOKEN);
    if (access == null) {
      throw new TokenException("the session holds no access token");
    }
    return tokens.exchange(access, audience).accessToken();
  }

  private Authentication fresh(Session session, Authentication authentication) {
    if (SessionTokens.expiresAt(authentication).isAfter(Instant.now().plusSeconds(EARLY_SECONDS))) {
      return authentication;
    }
    var refresh = SessionTokens.text(authentication, SessionTokens.REFRESH_TOKEN);
    if (refresh == null) {
      throw new TokenException("the session can not be refreshed");
    }
    var response = tokens.refresh(refresh);
    var attributes = new HashMap<>(authentication.getAttributes());
    attributes.put(SessionTokens.ACCESS_TOKEN, response.accessToken());
    var rotated = response.refreshToken();
    if (rotated != null) {
      attributes.put(SessionTokens.REFRESH_TOKEN, rotated);
    }
    var expiresIn = response.expiresIn();
    attributes.put(
        SessionTokens.EXPIRES_AT,
        Instant.now().getEpochSecond() + (expiresIn == null ? EARLY_SECONDS : expiresIn));
    var updated =
        Authentication.build(authentication.getName(), authentication.getRoles(), attributes);
    session.put(SecurityFilter.AUTHENTICATION.toString(), updated);
    return updated;
  }
}
