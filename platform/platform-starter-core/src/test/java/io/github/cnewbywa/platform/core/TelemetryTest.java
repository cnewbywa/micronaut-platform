package io.github.cnewbywa.platform.core;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class TelemetryTest {

  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  @Test
  @DisplayName("without a collector nothing is exported and there is no metrics endpoint")
  void offByDefault() throws IOException, InterruptedException {
    try (var server = ApplicationContext.run(EmbeddedServer.class)) {
      var context = server.getApplicationContext();
      assertThat(context.getProperty("micronaut.metrics.export.otlp.enabled", Boolean.class))
          .contains(false);
      assertThat(get(server.getURI().resolve("/metrics")).statusCode()).isEqualTo(404);
    }
  }

  @Test
  @DisplayName("a handler's log line carries the caller's trace id")
  void logsCarryTheTraceId() throws IOException, InterruptedException {
    var appender = new ListAppender<ILoggingEvent>();
    appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
    appender.start();
    var probe = (Logger) LoggerFactory.getLogger("probe");
    probe.addAppender(appender);
    try (var server = ApplicationContext.run(EmbeddedServer.class)) {
      get(server.getURI().resolve("/probe/log"));

      assertThat(appender.list)
          .singleElement()
          .satisfies(
              event -> assertThat(event.getMDCPropertyMap()).containsEntry("traceId", TRACE_ID));
    } finally {
      probe.detachAppender(appender);
    }
  }

  @Test
  @DisplayName("with a collector, traces and metrics are sent to it under the service's name")
  void exportsToTheCollector() throws IOException, InterruptedException {
    var received = new CopyOnWriteArrayList<Map.Entry<String, String>>();
    var collector =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    collector.createContext(
        "/",
        exchange -> {
          var body = exchange.getRequestBody().readAllBytes();
          received.add(
              Map.entry(
                  exchange.getRequestURI().getPath(),
                  new String(body, StandardCharsets.ISO_8859_1)));
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    collector.start();
    var url = "http://localhost:" + collector.getAddress().getPort();
    try {
      try (var server =
          ApplicationContext.run(
              EmbeddedServer.class,
              Map.of(
                  "micronaut.application.name", "probe-service",
                  "otel.traces.exporter", "otlp",
                  "otel.exporter.otlp.endpoint", url,
                  "otel.bsp.schedule.delay", "100",
                  "micronaut.metrics.export.otlp.enabled", true,
                  "micronaut.metrics.export.otlp.url", url + "/v1/metrics",
                  "micronaut.metrics.export.otlp.step", "PT1S"))) {
        get(server.getURI().resolve("/health"));
        get(server.getURI().resolve("/probe/log"));
        var deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline
            && !(sent(received, "/v1/traces") && sent(received, "/v1/metrics"))) {
          Thread.sleep(100);
        }
      }
    } finally {
      collector.stop(0);
    }

    assertThat(sent(received, "/v1/traces")).as("traces from probe-service").isTrue();
    assertThat(sent(received, "/v1/metrics")).as("metrics from probe-service").isTrue();
    assertThat(received)
        .filteredOn(e -> e.getKey().equals("/v1/traces"))
        .allSatisfy(e -> assertThat(e.getValue()).contains("/probe/log").doesNotContain("/health"));
  }

  private static boolean sent(List<Map.Entry<String, String>> received, String path) {
    return received.stream()
        .anyMatch(e -> e.getKey().equals(path) && e.getValue().contains("probe-service"));
  }

  private static HttpResponse<String> get(URI uri) throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      var request =
          HttpRequest.newBuilder(uri)
              .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01")
              .build();
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
