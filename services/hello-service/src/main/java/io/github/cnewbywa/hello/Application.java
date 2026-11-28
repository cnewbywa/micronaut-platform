package io.github.cnewbywa.hello;

import io.micronaut.runtime.Micronaut;

/** Entry point. */
public final class Application {

  private Application() {}

  public static void main(String[] args) {
    Micronaut.run(Application.class, args);
  }
}
