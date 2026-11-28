package io.github.cnewbywa.__PACKAGE__;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;

/** Placeholder endpoint that proves the service is up. */
@Controller("/hello")
@ExecuteOn(TaskExecutors.BLOCKING)
public class HelloController {

  @Get
  public Greeting hello() {
    return new Greeting("__NAME__", "hello");
  }
}
