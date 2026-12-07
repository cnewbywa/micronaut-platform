package io.github.cnewbywa.platform.test;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Stands in for an OpenTelemetry collector: notes which kinds of telemetry have arrived. */
public final class FakeCollector implements AutoCloseable {

  private final Set<String> received = ConcurrentHashMap.newKeySet();
  private final HttpServer server;

  /** Starts listening on a free local port. */
  public FakeCollector() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    server.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          received.add(exchange.getRequestURI().getPath());
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    server.start();
  }

  /**
   * The environment that makes a service export here: the three settings that switch export on, and
   * short intervals so that a test need not wait.
   */
  public Map<String, String> environment() {
    return Map.of(
        "OTEL_EXPORTER_OTLP_ENDPOINT", "http://localhost:" + server.getAddress().getPort(),
        "OTEL_TRACES_EXPORTER", "otlp",
        "MICRONAUT_METRICS_EXPORT_OTLP_ENABLED", "true",
        "MICRONAUT_METRICS_EXPORT_OTLP_STEP", "PT1S",
        "OTEL_BSP_SCHEDULE_DELAY", "200");
  }

  /**
   * Waits up to 20 seconds for both traces and metrics.
   *
   * @return the paths that have been posted to
   */
  public Set<String> await() throws InterruptedException {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (!received.containsAll(Set.of("/v1/traces", "/v1/metrics"))
        && Instant.now().isBefore(deadline)) {
      Thread.sleep(100);
    }
    return Set.copyOf(received);
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
