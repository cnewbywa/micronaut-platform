package io.github.cnewbywa.bff.auth;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.rules.SecurityRule;
import io.micronaut.serde.annotation.Serdeable;
import java.util.Objects;

/** Tells the single-page app who is signed in; 401 when nobody is. */
@Controller("/api/session")
@Secured(SecurityRule.IS_AUTHENTICATED)
class SessionController {

  @Serdeable
  record SignedIn(String username) {}

  @Get
  SignedIn current(Authentication authentication) {
    return new SignedIn(
        Objects.requireNonNullElse(
            SessionTokens.text(authentication, SessionTokens.USERNAME), authentication.getName()));
  }
}
