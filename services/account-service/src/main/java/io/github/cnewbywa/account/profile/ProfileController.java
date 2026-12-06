package io.github.cnewbywa.account.profile;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Put;
import io.micronaut.http.exceptions.HttpStatusException;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.rules.SecurityRule;
import io.micronaut.validation.Validated;
import jakarta.validation.Valid;
import java.util.Locale;
import java.util.UUID;

/** The signed-in person's own profile. */
@Controller("/api/accounts/me")
@Secured(SecurityRule.IS_AUTHENTICATED)
@Validated
@ExecuteOn(TaskExecutors.BLOCKING)
class ProfileController {

  private final ProfileService service;

  ProfileController(ProfileService service) {
    this.service = service;
  }

  @Get
  ProfileResponse me(Authentication authentication) {
    try {
      return ProfileResponse.of(
          service.currentOrCreate(subject(authentication), handle(authentication)));
    } catch (HandleTakenException e) {
      throw new HttpStatusException(HttpStatus.CONFLICT, e.detail());
    }
  }

  @Put
  ProfileResponse update(Authentication authentication, @Valid @Body ProfileUpdate update) {
    try {
      return ProfileResponse.of(
          service.update(subject(authentication), handle(authentication), update));
    } catch (HandleTakenException e) {
      throw new HttpStatusException(HttpStatus.CONFLICT, e.detail());
    } catch (InvalidProfileException e) {
      throw new HttpStatusException(HttpStatus.BAD_REQUEST, e.detail());
    }
  }

  private static UUID subject(Authentication authentication) {
    try {
      return UUID.fromString(authentication.getName());
    } catch (IllegalArgumentException e) {
      throw new HttpStatusException(HttpStatus.UNAUTHORIZED, "The token has no valid subject.");
    }
  }

  private static String handle(Authentication authentication) {
    var username = authentication.getAttributes().get("preferred_username");
    if (username instanceof String handle && !handle.isBlank()) {
      return handle.toLowerCase(Locale.ROOT);
    }
    throw new HttpStatusException(HttpStatus.UNAUTHORIZED, "The token has no username.");
  }
}
