package io.github.cnewbywa.__PACKAGE__;

import io.micronaut.serde.annotation.Serdeable;

/** Response body of the hello endpoint. */
@Serdeable
public record Greeting(String service, String message) {}
