package io.github.cnewbywa.bff.auth;

import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.filters.SecurityFilter;
import io.micronaut.session.Session;
import io.micronaut.session.SessionStore;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * The token to call one service with: the person's access token (refreshed when it is about to
 * expire) exchanged for one whose audience is only that service.
 */
@Singleton
public class ServiceTokens {

  private static final long EARLY_SECONDS = 30;
  private static final int LOCKS = 64;
  // Nothing may wait for ever: calls of other sessions can share a lock.
  private static final long LOCK_SECONDS = 15;
  private static final long STORE_SECONDS = 5;

  private final TokenClient tokens;
  private final SessionStore<Session> sessions;
  private final ReentrantLock[] locks = new ReentrantLock[LOCKS];

  ServiceTokens(TokenClient tokens, SessionStore<Session> sessions) {
    this.tokens = tokens;
    this.sessions = sessions;
    Arrays.setAll(locks, i -> new ReentrantLock());
  }

  public String forAudience(Session session, Authentication authentication, String audience) {
    try {
      var current =
          isFresh(authentication)
              ? authentication
              : renewed(session, authentication, ServiceTokens::isFresh);
      try {
        return exchange(current, audience);
      } catch (TokenException e) {
        if (e.reason() != TokenException.Reason.REFUSED) {
          throw e;
        }
        // The provider may have ended the session while the access token still looked valid. A
        // refresh tells: it is rejected then, and otherwise the new token gets one more try.
        var refused = SessionTokens.text(current, SessionTokens.ACCESS_TOKEN);
        var replaced =
            renewed(
                session,
                current,
                a -> !Objects.equals(SessionTokens.text(a, SessionTokens.ACCESS_TOKEN), refused));
        return exchange(replaced, audience);
      }
    } catch (TokenException e) {
      if (e.reason() == TokenException.Reason.SIGN_IN_AGAIN) {
        // Signed out for good. Deleting the session would not do: the request's copy is saved again
        // when the request ends.
        session.remove(SecurityFilter.AUTHENTICATION.toString());
        stored(sessions.save(session));
      }
      throw e;
    }
  }

  private String exchange(Authentication authentication, String audience) {
    var access = SessionTokens.text(authentication, SessionTokens.ACCESS_TOKEN);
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
  private Authentication renewed(
      Session request, Authentication authentication, Predicate<Authentication> usable) {
    var lock = locks[Math.floorMod(request.getId().hashCode(), LOCKS)];
    acquire(lock);
    try {
      var latest =
          stored(sessions.findSession(request.getId()))
              .flatMap(s -> s.get(SecurityFilter.AUTHENTICATION.toString(), Authentication.class))
              .orElse(authentication);
      var updated = usable.test(latest) ? latest : refresh(latest);
      request.put(SecurityFilter.AUTHENTICATION.toString(), updated);
      // Saved now, not at the end of the request, so that waiting calls see it.
      stored(sessions.save(request));
      return updated;
    } finally {
      lock.unlock();
    }
  }

  private static void acquire(ReentrantLock lock) {
    try {
      if (!lock.tryLock(LOCK_SECONDS, TimeUnit.SECONDS)) {
        throw new TokenException(
            TokenException.Reason.UNAVAILABLE, "timed out waiting to refresh the token");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TokenException("interrupted while waiting to refresh the token", e);
    }
  }

  private static <T> T stored(CompletableFuture<T> operation) {
    try {
      return operation.orTimeout(STORE_SECONDS, TimeUnit.SECONDS).join();
    } catch (CompletionException e) {
      throw new TokenException("the session store did not answer", e);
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
