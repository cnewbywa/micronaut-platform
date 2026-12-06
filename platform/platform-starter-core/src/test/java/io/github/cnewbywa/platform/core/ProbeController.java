package io.github.cnewbywa.platform.core;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.validation.Validated;
import jakarta.validation.constraints.Min;

@Controller("/probe")
@Validated
@ExecuteOn(TaskExecutors.BLOCKING)
class ProbeController {

  @Get("/id")
  String id() {
    return RequestContext.current().map(RequestContext::requestId).orElse("none");
  }

  @Get("/positive")
  String positive(@QueryValue @Min(1) int n) {
    return "ok " + n;
  }
}
