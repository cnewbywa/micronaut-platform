package io.github.cnewbywa.platform.core;

import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.client.HttpClient;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.validation.Validated;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.net.URI;
import org.slf4j.LoggerFactory;

@Controller("/probe")
@Validated
@ExecuteOn(TaskExecutors.BLOCKING)
class ProbeController {

  private final ApplicationContext context;

  ProbeController(ApplicationContext context) {
    this.context = context;
  }

  @Get("/id")
  String id() {
    return RequestContext.current().map(RequestContext::requestId).orElse("none");
  }

  /** Calls itself with the framework's client, which tracing instruments when it is a bean. */
  @Get("/call")
  String call(HttpRequest<?> request) throws IOException {
    var self = URI.create("http://localhost:" + request.getServerAddress().getPort()).toURL();
    try (var client = context.createBean(HttpClient.class, self)) {
      return client.toBlocking().retrieve("/probe/id?token=client-marker");
    }
  }

  @Get("/log")
  String log() {
    LoggerFactory.getLogger("probe").info("handled");
    return "logged";
  }

  @Get("/boom")
  String boom() {
    throw new IllegalStateException("secret internal detail");
  }

  @Get("/positive")
  String positive(@QueryValue @Min(1) int n) {
    return "ok " + n;
  }
}
