package io.github.cnewbywa.account.profile;

import io.micronaut.serde.annotation.Serdeable;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Domain events written to the outbox. */
final class ProfileEvents {

  private ProfileEvents() {}

  @Serdeable
  record UserRegistered(UUID userId, String handle, String language, OffsetDateTime occurredAt) {}

  @Serdeable
  record ProfileUpdated(
      UUID userId, String displayName, String visibility, OffsetDateTime occurredAt) {}
}
