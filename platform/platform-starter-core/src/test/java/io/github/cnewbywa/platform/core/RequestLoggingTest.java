package io.github.cnewbywa.platform.core;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.JsonEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.read.ListAppender;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

@MicronautTest
class RequestLoggingTest {

  @Inject EmbeddedServer server;

  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private Logger probe = (Logger) LoggerFactory.getLogger("probe");

  @BeforeEach
  void attach() {
    appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
    appender.start();
    probe.addAppender(appender);
  }

  @AfterEach
  void detach() {
    probe.detachAppender(appender);
  }

  @Test
  @DisplayName("a log line from a handler carries that request's id, and the next request's own")
  void handlerLogsCarryTheRequestId() throws IOException, InterruptedException {
    var first = get("/probe/log", "request-id-one");
    var second = get("/probe/log", "request-id-two");

    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(second.statusCode()).isEqualTo(200);
    var ids = new ArrayList<String>();
    for (var event : List.copyOf(appender.list)) {
      ids.add(event.getMDCPropertyMap().get("requestId"));
    }
    assertThat(ids).containsExactly("request-id-one", "request-id-two");
  }

  @Test
  @DisplayName("the platform logging config writes one JSON object with the request id")
  void platformConfigWritesJson() throws Exception {
    var context = new LoggerContext();
    var xml = "<configuration><include resource=\"platform-logback.xml\"/></configuration>";
    var configurator = new JoranConfigurator();
    configurator.setContext(context);
    configurator.doConfigure(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    var console =
        (ConsoleAppender<ILoggingEvent>)
            context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).getAppender("PLATFORM_JSON");
    var encoder = (JsonEncoder) console.getEncoder();

    var event = new ch.qos.logback.classic.spi.LoggingEvent();
    event.setLoggerContext(context);
    event.setLevel(ch.qos.logback.classic.Level.INFO);
    event.setMessage("hello {}");
    event.setArgumentArray(new Object[] {"world"});
    event.setMDCPropertyMap(java.util.Map.of("requestId", "abc-12345"));
    var line = new String(encoder.encode(event), StandardCharsets.UTF_8);

    assertThat(line)
        .startsWith("{")
        .contains("\"formattedMessage\":\"hello world\"")
        .contains("\"requestId\":\"abc-12345\"");
  }

  @Test
  @DisplayName("an unhandled exception is a 500 problem detail without the exception message")
  void unhandledExceptionHidesDetails() throws IOException, InterruptedException {
    var response = get("/probe/boom", null);

    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(response.headers().firstValue("Content-Type").orElseThrow())
        .startsWith("application/problem+json");
    assertThat(response.body()).doesNotContain("secret internal detail");
  }

  private HttpResponse<String> get(String path, @org.jspecify.annotations.Nullable String id)
      throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      var builder = HttpRequest.newBuilder(server.getURI().resolve(path));
      if (id != null) {
        builder.header("X-Request-Id", id);
      }
      return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
