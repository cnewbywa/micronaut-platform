package io.github.cnewbywa.hello;

import io.micronaut.serde.annotation.Serdeable;

/** Response body of the hello endpoint. */
@Serdeable
public record Greeting(String service, String message) {}
