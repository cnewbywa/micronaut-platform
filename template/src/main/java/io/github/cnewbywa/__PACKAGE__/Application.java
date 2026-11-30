package io.github.cnewbywa.__PACKAGE__;

import io.micronaut.runtime.Micronaut;

/** Entry point. */
public final class Application {

  private Application() {}

  public static void main(String[] args) {
    if (args.length == 1 && "--healthcheck".equals(args[0])) {
      var port = System.getenv().getOrDefault("MICRONAUT_SERVER_PORT", "8080");
      System.exit(Healthcheck.check(Integer.parseInt(port)));
    }
    Micronaut.run(Application.class, args);
  }
}
