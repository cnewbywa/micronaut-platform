package io.github.cnewbywa.bff.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.serde.annotation.Serdeable;
import org.jspecify.annotations.Nullable;

/** The parts of a token endpoint answer the BFF uses. */
@Serdeable
record TokenResponse(
    @JsonProperty("access_token") String accessToken,
    @JsonProperty("refresh_token") @Nullable String refreshToken,
    @JsonProperty("expires_in") @Nullable Integer expiresIn) {}
