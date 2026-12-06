package io.github.cnewbywa.spike;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import java.util.Map;

/** Runs every library probe and reports one line per library. */
@Controller("/spike")
@ExecuteOn(TaskExecutors.BLOCKING)
public class SpikeController {

  private final Probes probes;

  SpikeController(Probes probes) {
    this.probes = probes;
  }

  @Get
  public Map<String, String> run() {
    return probes.runAll();
  }
}
