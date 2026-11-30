package io.github.cnewbywa.__PACKAGE__;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Starts the native binary and calls it. Runs only with the native profile. */
@Tag("native")
@EnabledIfSystemProperty(named = "native.binary", matches = ".+")
class NativeSmokeIT {

  @Test
  @DisplayName("the native binary starts and answers health and hello")
  void startsAndAnswers() throws IOException, InterruptedException {
    int port;
    try (var socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    var builder = new ProcessBuilder(System.getProperty("native.binary")).inheritIO();
    builder.environment().put("MICRONAUT_SERVER_PORT", Integer.toString(port));
    var process = builder.start();
    try (var client = HttpClient.newHttpClient()) {
      var base = URI.create("http://localhost:" + port);
      assertThat(await(client, base.resolve("/health"), process)).contains("UP");
      assertThat(await(client, base.resolve("/hello"), process)).contains("__NAME__");
      assertThat(runHealthcheck(port)).isZero();
    } finally {
      process.destroy();
    }
  }

  private static int runHealthcheck(int port) throws IOException, InterruptedException {
    var builder =
        new ProcessBuilder(System.getProperty("native.binary"), "--healthcheck").inheritIO();
    builder.environment().put("MICRONAUT_SERVER_PORT", Integer.toString(port));
    return builder.start().waitFor();
  }

  private static String await(HttpClient client, URI uri, Process process)
      throws InterruptedException {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (Instant.now().isBefore(deadline) && process.isAlive()) {
      try {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 200) {
          return response.body();
        }
      } catch (IOException notYetListening) {
        Thread.sleep(100);
      }
    }
    throw new AssertionError("no 200 response from " + uri);
  }
}
