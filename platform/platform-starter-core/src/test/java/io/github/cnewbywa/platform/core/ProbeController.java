package io.github.cnewbywa.platform.core;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.validation.Validated;
import jakarta.validation.constraints.Min;
import org.slf4j.LoggerFactory;

@Controller("/probe")
@Validated
@ExecuteOn(TaskExecutors.BLOCKING)
class ProbeController {

  @Get("/id")
  String id() {
    return RequestContext.current().map(RequestContext::requestId).orElse("none");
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
