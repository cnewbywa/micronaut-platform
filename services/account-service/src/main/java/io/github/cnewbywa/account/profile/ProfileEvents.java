package io.github.cnewbywa.account.profile;

import io.micronaut.serde.annotation.Serdeable;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Domain events written to the outbox. They carry ids and settings only, no personal data (handle,
 * name, bio): add such fields only together with a way to erase them from the outbox.
 */
final class ProfileEvents {

  private ProfileEvents() {}

  @Serdeable
  record UserRegistered(UUID userId, String language, OffsetDateTime occurredAt) {}

  @Serdeable
  record ProfileUpdated(UUID userId, String visibility, OffsetDateTime occurredAt) {}
}
