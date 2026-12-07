package io.github.cnewbywa.bff.auth;

import io.micronaut.security.authentication.Authentication;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** The names under which the signed-in person's tokens are kept in the server-side session. */
final class SessionTokens {

  static final String USERNAME = "preferred_username";
  static final String ACCESS_TOKEN = "access_token";
  static final String REFRESH_TOKEN = "refresh_token";
  static final String EXPIRES_AT = "expires_at";

  private SessionTokens() {}

  static @Nullable String text(Authentication authentication, String name) {
    return authentication.getAttributes().get(name) instanceof String value ? value : null;
  }

  static Instant expiresAt(Authentication authentication) {
    return authentication.getAttributes().get(EXPIRES_AT) instanceof Number seconds
        ? Instant.ofEpochSecond(seconds.longValue())
        : Instant.EPOCH;
  }
}
