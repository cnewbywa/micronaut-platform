package io.github.cnewbywa.bff.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.serde.annotation.Serdeable;

/** The one value needed from the provider's discovery document. */
@Serdeable
record Discovery(@JsonProperty("token_endpoint") String tokenEndpoint) {}
