package io.github.cnewbywa.__PACKAGE__;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;

/**
 * The container's health check: the runtime image has no shell or HTTP tools, so the service checks
 * itself with {@code --healthcheck}.
 */
final class Healthcheck {

  private static final int TIMEOUT_MILLIS = 2000;

  private Healthcheck() {}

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
