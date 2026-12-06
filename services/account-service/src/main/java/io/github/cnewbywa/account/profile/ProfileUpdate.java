package io.github.cnewbywa.account.profile;

import io.micronaut.serde.annotation.Serdeable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** The parts of a profile a person can change. */
@Serdeable
public record ProfileUpdate(
    @NotBlank @Size(max = 50) String displayName,
    @Nullable @Size(max = 280) String bio,
    @NotBlank @Pattern(regexp = "en|fi|sv") String language,
    @NotBlank @Size(max = 64) String timeZone,
    @NotBlank @Pattern(regexp = "public|private") String visibility) {}
