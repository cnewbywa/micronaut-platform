package io.github.cnewbywa.__PACKAGE__;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Starts the native binary and calls it. Runs only with the native profile. */
@Tag("native")
@EnabledIfSystemProperty(named = "native.binary", matches = ".+")
class NativeSmokeIT {

  @Test
  @DisplayName("the native binary starts, answers and sends traces and metrics to a collector")
  void startsAndAnswers() throws IOException, InterruptedException {
    int port;
    try (var socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    Set<String> received = ConcurrentHashMap.newKeySet();
    var collector = collector(received);
    var builder = new ProcessBuilder(System.getProperty("native.binary")).inheritIO();
    var environment = builder.environment();
    environment.put("MICRONAUT_SERVER_PORT", Integer.toString(port));
    // The three settings that switch export on, and short intervals so the test need not wait.
    environment.put(
        "OTEL_EXPORTER_OTLP_ENDPOINT", "http://localhost:" + collector.getAddress().getPort());
    environment.put("OTEL_TRACES_EXPORTER", "otlp");
    environment.put("MICRONAUT_METRICS_EXPORT_OTLP_ENABLED", "true");
    environment.put("MICRONAUT_METRICS_EXPORT_OTLP_STEP", "PT1S");
    environment.put("OTEL_BSP_SCHEDULE_DELAY", "200");
    var process = builder.start();
    try (var client = HttpClient.newHttpClient()) {
      var base = URI.create("http://localhost:" + port);
      assertThat(await(client, base.resolve("/health"), process)).contains("UP");
      assertThat(await(client, base.resolve("/hello"), process)).contains("__NAME__");
      assertThat(runHealthcheck(port)).isZero();
      var deadline = Instant.now().plus(Duration.ofSeconds(20));
      while (received.size() < 2 && Instant.now().isBefore(deadline)) {
        Thread.sleep(100);
      }
      assertThat(received).contains("/v1/traces", "/v1/metrics");
    } finally {
      process.destroy();
      collector.stop(0);
    }
  }

  private static HttpServer collector(Set<String> received) throws IOException {
    var collector =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    collector.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          received.add(exchange.getRequestURI().getPath());
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    collector.start();
    return collector;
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
