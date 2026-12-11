package io.github.cnewbywa.bff.auth;

import io.micronaut.serde.annotation.Serdeable;

/**
 * The answer to a logout that could not end the provider's session: the browser has to visit this
 * page to finish signing out. Every other successful logout is answered with a redirect.
 */
@Serdeable
record SignedOut(String endSessionUrl) {}
