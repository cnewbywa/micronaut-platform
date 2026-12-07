package io.github.cnewbywa.bff.auth;

import io.micronaut.serde.annotation.Serdeable;
import org.jspecify.annotations.Nullable;

/** The error code of a refused OAuth request. */
@Serdeable
record ErrorResponse(@Nullable String error) {}
