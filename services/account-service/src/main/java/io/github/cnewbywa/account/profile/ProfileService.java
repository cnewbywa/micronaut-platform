package io.github.cnewbywa.account.profile;

import io.github.cnewbywa.platform.data.OutboxPublisher;
import io.github.cnewbywa.platform.data.Uuid7;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.exceptions.HttpStatusException;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Reads and changes profiles; every change writes its event to the outbox in the same transaction.
 */
@Singleton
public class ProfileService {

  private static final String AGGREGATE = "account";

  private final ProfileRepository profiles;
  private final OutboxPublisher outbox;

  ProfileService(ProfileRepository profiles, OutboxPublisher outbox) {
    this.profiles = profiles;
    this.outbox = outbox;
  }

  /** The person's profile; created from their first sign-in when it does not exist yet. */
  @Transactional
  public Profile currentOrCreate(UUID subject, String handle) {
    var existing = profiles.findBySubject(subject);
    if (existing.isPresent()) {
      return existing.get();
    }
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    var id = Uuid7.next();
    var inserted = profiles.insertIfAbsent(id, subject, handle, handle, "en", "UTC", now);
    if (inserted == 1) {
      outbox.publish(
          AGGREGATE,
          id,
          "user-registered",
          new ProfileEvents.UserRegistered(id, handle, "en", now));
    }
    return profiles
        .findBySubject(subject)
        .orElseThrow(
            () -> new HttpStatusException(HttpStatus.CONFLICT, "The handle is already taken."));
  }

  /** Changes the person's own profile. */
  @Transactional
  public Profile update(UUID subject, String handle, ProfileUpdate update) {
    try {
      ZoneId.of(update.timeZone());
    } catch (DateTimeException e) {
      throw new HttpStatusException(HttpStatus.BAD_REQUEST, "Unknown time zone.");
    }
    var current = currentOrCreate(subject, handle);
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    profiles.updateBySubject(
        subject,
        update.displayName().strip(),
        update.bio(),
        update.language(),
        update.timeZone(),
        update.visibility(),
        now);
    outbox.publish(
        AGGREGATE,
        current.id(),
        "profile-updated",
        new ProfileEvents.ProfileUpdated(
            current.id(), update.displayName().strip(), update.visibility(), now));
    return profiles.findBySubject(subject).orElseThrow();
  }
}
