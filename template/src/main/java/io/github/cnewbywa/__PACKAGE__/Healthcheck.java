package io.github.cnewbywa.__PACKAGE__;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The container's health check: the runtime image has no shell or HTTP tools, so the service checks
 * itself with {@code --healthcheck}.
 */
final class Healthcheck {

  private static final int TIMEOUT_MILLIS = 2000;

  private Healthcheck() {}

  /** The exit code when asked for a health check; empty when the service should start normally. */
  static OptionalInt run(String[] args, Map<String, String> environment) {
    if (args.length != 1 || !"--healthcheck".equals(args[0])) {
      return OptionalInt.empty();
    }
    var port = environment.getOrDefault("MICRONAUT_SERVER_PORT", "8080");
    return OptionalInt.of(check(Integer.parseInt(port)));
  }

  /** Returns the process exit code: 0 when {@code /health} answers 200, otherwise 1. */
  static int check(int port) {
    try {
      var url = URI.create("http://127.0.0.1:" + port + "/health").toURL();
      var connection = (HttpURLConnection) url.openConnection();
      connection.setConnectTimeout(TIMEOUT_MILLIS);
      connection.setReadTimeout(TIMEOUT_MILLIS);
      return connection.getResponseCode() == HttpURLConnection.HTTP_OK ? 0 : 1;
    } catch (IOException unreachable) {
      return 1;
    }
  }
}
