package io.github.cnewbywa.bff.auth;

import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.filters.SecurityFilter;
import io.micronaut.session.Session;
import io.micronaut.session.SessionStore;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The token to call one service with: the person's access token (refreshed when it is about to
 * expire) exchanged for one whose audience is only that service.
 */
@Singleton
public class ServiceTokens {

  private static final long EARLY_SECONDS = 30;
  private static final int LOCKS = 64;

  private final TokenClient tokens;
  private final SessionStore<Session> sessions;
  private final ReentrantLock[] locks = new ReentrantLock[LOCKS];

  ServiceTokens(TokenClient tokens, SessionStore<Session> sessions) {
    this.tokens = tokens;
    this.sessions = sessions;
    Arrays.setAll(locks, i -> new ReentrantLock());
  }

  public String forAudience(Session session, Authentication authentication, String audience) {
    var current = isFresh(authentication) ? authentication : refreshOnce(session, authentication);
    var access = SessionTokens.text(current, SessionTokens.ACCESS_TOKEN);
    if (access == null) {
      throw new TokenException(
          TokenException.Reason.SIGN_IN_AGAIN, "the session holds no access token");
    }
    return tokens.exchange(access, audience).accessToken();
  }

  private static boolean isFresh(Authentication authentication) {
    return SessionTokens.expiresAt(authentication)
        .isAfter(Instant.now().plusSeconds(EARLY_SECONDS));
  }

  /**
   * Parallel calls of one session must not each spend the refresh token: they queue here, and all
   * but the first find the new token in the stored session. This covers one instance; across
   * instances the realm must keep allowing a refresh token to be used again (its default).
   */
  private Authentication refreshOnce(Session request, Authentication authentication) {
    var lock = locks[Math.floorMod(request.getId().hashCode(), LOCKS)];
    lock.lock();
    try {
      var stored =
          sessions
              .findSession(request.getId())
              .join()
              .flatMap(s -> s.get(SecurityFilter.AUTHENTICATION.toString(), Authentication.class));
      var latest = stored.orElse(authentication);
      var updated = isFresh(latest) ? latest : refresh(latest);
      request.put(SecurityFilter.AUTHENTICATION.toString(), updated);
      // Saved now, not at the end of the request, so that waiting calls see it.
      sessions.save(request).join();
      return updated;
    } finally {
      lock.unlock();
    }
  }

  private Authentication refresh(Authentication authentication) {
    var refresh = SessionTokens.text(authentication, SessionTokens.REFRESH_TOKEN);
    if (refresh == null) {
      throw new TokenException(
          TokenException.Reason.SIGN_IN_AGAIN, "the session can not be refreshed");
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
    return Authentication.build(authentication.getName(), authentication.getRoles(), attributes);
  }
}
