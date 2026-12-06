package io.github.cnewbywa.account.profile;

import io.micronaut.data.annotation.Query;
import io.micronaut.data.jdbc.annotation.JdbcRepository;
import io.micronaut.data.model.query.builder.sql.Dialect;
import io.micronaut.data.repository.CrudRepository;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@JdbcRepository(dialect = Dialect.POSTGRES)
interface ProfileRepository extends CrudRepository<Profile, UUID> {

  Optional<Profile> findBySubject(UUID subject);

  /**
   * Inserts the first profile of a person; returns 0 when one already exists. Accounts are public
   * by default (the application plan); a person can switch to private.
   */
  @Query(
      """
      insert into account_profile
        (id, subject, handle, display_name, language, time_zone, visibility, status, created_at, updated_at)
      values
        (:id, :subject, :handle, :displayName, :language, :timeZone, 'public', 'active', :now, :now)
      on conflict do nothing\
      """)
  int insertIfAbsent(
      UUID id,
      UUID subject,
      String handle,
      String displayName,
      String language,
      String timeZone,
      OffsetDateTime now);

  @Query(
      """
      update account_profile
         set display_name = :displayName, bio = :bio, language = :language,
             time_zone = :timeZone, visibility = :visibility, updated_at = :now
       where subject = :subject\
      """)
  int updateBySubject(
      UUID subject,
      String displayName,
      @Nullable String bio,
      String language,
      String timeZone,
      String visibility,
      OffsetDateTime now);
}
