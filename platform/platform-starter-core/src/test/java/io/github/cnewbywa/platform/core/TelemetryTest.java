package io.github.cnewbywa.platform.core;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.context.ApplicationContext;
import io.micronaut.core.propagation.MutablePropagatedContext;
import io.micronaut.core.propagation.PropagatedContext;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class TelemetryTest {

  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  @Test
  @DisplayName("until export is switched on nothing is sent, and there is no metrics endpoint")
  void offByDefault() throws IOException, InterruptedException {
    var received = new CopyOnWriteArrayList<Map.Entry<String, String>>();
    var collector = collector(received);
    // Everything points at the collector and pushes often; only the switches are left alone.
    try (var server =
        ApplicationContext.run(
            EmbeddedServer.class,
            Map.of(
                "otel.exporter.otlp.endpoint",
                url(collector),
                "otel.bsp.schedule.delay",
                "100",
                "micronaut.metrics.export.otlp.url",
                url(collector) + "/v1/metrics",
                "micronaut.metrics.export.otlp.step",
                "PT1S"))) {
      get(server.getURI().resolve("/probe/log"));
      Thread.sleep(2_500);
      assertThat(get(server.getURI().resolve("/metrics")).statusCode()).isEqualTo(404);
    } finally {
      // Closing the server above would have flushed anything waiting to be sent.
      collector.stop(0);
    }

    assertThat(received).isEmpty();
  }

  @Test
  @DisplayName("a handler's log line carries the caller's trace id, or a new one for each request")
  void logsCarryTheTraceId() throws IOException, InterruptedException {
    var appender = new ListAppender<ILoggingEvent>();
    appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
    appender.start();
    var probe = (Logger) LoggerFactory.getLogger("probe");
    probe.addAppender(appender);
    try (var server = ApplicationContext.run(EmbeddedServer.class);
        var client = HttpClient.newHttpClient()) {
      get(server.getURI().resolve("/probe/log"));
      var plain = HttpRequest.newBuilder(server.getURI().resolve("/probe/log")).build();
      client.send(plain, HttpResponse.BodyHandlers.discarding());
      client.send(plain, HttpResponse.BodyHandlers.discarding());

      var ids = new ArrayList<String>();
      for (var event : List.copyOf(appender.list)) {
        ids.add(event.getMDCPropertyMap().get("traceId"));
      }
      assertThat(ids).hasSize(3).doesNotContainNull().doesNotHaveDuplicates().startsWith(TRACE_ID);
    } finally {
      probe.detachAppender(appender);
    }
  }

  @Test
  @DisplayName("traces and metrics get the same service name, and the other attributes are kept")
  void serviceName() {
    var resource = "micronaut.metrics.export.otlp.resourceAttributes";
    var own = "service.name=${micronaut.application.name:unknown_service}";

    assertThat(TelemetryDefaults.defaults(null, null))
        .containsEntry(resource, own)
        .doesNotContainKey("otel.service.name");
    assertThat(TelemetryDefaults.defaults(" ", "a=b"))
        .containsEntry(resource, own + ",a=b")
        .doesNotContainKey("otel.service.name");
    assertThat(TelemetryDefaults.defaults(null, "a=b, service.name=listed"))
        .containsEntry(resource, "service.name=listed,a=b")
        .containsEntry("otel.service.name", "listed");
    assertThat(TelemetryDefaults.defaults("named", "service.name=listed,a=b"))
        .containsEntry(resource, "service.name=named,a=b")
        .containsEntry("otel.service.name", "named");
  }

  @Test
  @DisplayName("a trace id leaves the logging context with its request")
  void traceIdIsRemoved() {
    var element = new TraceLoggingFilter.TraceId(TRACE_ID);

    var previous = element.updateThreadContext();
    assertThat(MDC.get("traceId")).isEqualTo(TRACE_ID);
    element.restoreThreadContext(previous);
    assertThat(MDC.get("traceId")).isNull();
  }

  @Test
  @DisplayName("without a span, as on health checks, no trace id is added")
  void noSpanNoTraceId() {
    var context = MutablePropagatedContext.of(PropagatedContext.empty());

    new TraceLoggingFilter().begin(context);

    assertThat(Objects.requireNonNull(context.getContext()).getAllElements()).isEmpty();
  }

  @Test
  @DisplayName("with a collector, traces and metrics are sent to it under the service's name")
  void exportsToTheCollector() throws IOException, InterruptedException {
    var received = new CopyOnWriteArrayList<Map.Entry<String, String>>();
    var collector = collector(received);
    var url = url(collector);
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
        get(server.getURI().resolve("/probe/log?code=query-marker"));
        get(server.getURI().resolve("/probe/call"));
        var deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        // Spans go out in batches as they end, so wait for the last of them: the client's.
        while (System.nanoTime() < deadline
            && !(traces(received).contains("url.full") && sent(received, "/v1/metrics"))) {
          Thread.sleep(100);
        }
      }
    } finally {
      collector.stop(0);
    }

    assertThat(sent(received, "/v1/traces")).as("traces from probe-service").isTrue();
    assertThat(sent(received, "/v1/metrics")).as("metrics from probe-service").isTrue();
    assertThat(traces(received))
        .contains("/probe/log", "url.query", "url.full", "?REDACTED")
        .doesNotContain("/health", "query-marker", "client-marker");
  }

  /** Everything sent as traces so far. */
  private static String traces(List<Map.Entry<String, String>> received) {
    return received.stream()
        .filter(e -> e.getKey().equals("/v1/traces"))
        .map(Map.Entry::getValue)
        .collect(Collectors.joining());
  }

  private static HttpServer collector(List<Map.Entry<String, String>> received) throws IOException {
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
    return collector;
  }

  private static String url(HttpServer collector) {
    return "http://localhost:" + collector.getAddress().getPort();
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
