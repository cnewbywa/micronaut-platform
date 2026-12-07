package io.github.cnewbywa.bff.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.serde.annotation.Serdeable;
import org.jspecify.annotations.Nullable;

/**
 * The values needed from the provider's discovery document. Only logout needs the second one, so a
 * document without it must not stop refresh and exchange.
 */
@Serdeable
record Discovery(
    @JsonProperty("token_endpoint") String tokenEndpoint,
    @JsonProperty("end_session_endpoint") @Nullable String endSessionEndpoint) {}
