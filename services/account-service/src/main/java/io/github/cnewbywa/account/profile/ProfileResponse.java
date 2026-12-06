package io.github.cnewbywa.account.profile;

import io.micronaut.serde.annotation.Serdeable;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What the API returns for a profile. */
@Serdeable
public record ProfileResponse(
    UUID id,
    String handle,
    String displayName,
    @Nullable String bio,
    String language,
    String timeZone,
    String visibility,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {

  static ProfileResponse of(Profile profile) {
    return new ProfileResponse(
        profile.id(),
        profile.handle(),
        profile.displayName(),
        profile.bio(),
        profile.language(),
        profile.timeZone(),
        profile.visibility(),
        profile.createdAt(),
        profile.updatedAt());
  }
}
