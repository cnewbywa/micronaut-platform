package io.github.cnewbywa.account.profile;

import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One row of {@code account_profile}. Times are stored in UTC and carry their offset. */
@MappedEntity("account_profile")
public record Profile(
    @Id UUID id,
    UUID subject,
    String handle,
    String displayName,
    @Nullable String bio,
    String language,
    String timeZone,
    String visibility,
    String status,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {}
