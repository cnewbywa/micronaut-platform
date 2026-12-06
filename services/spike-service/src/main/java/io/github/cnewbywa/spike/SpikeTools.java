package io.github.cnewbywa.spike;

import io.micronaut.mcp.annotations.Tool;
import io.micronaut.mcp.annotations.ToolArg;
import jakarta.inject.Singleton;

/** A tool exposed over the MCP HTTP transport at /mcp. */
@Singleton
public class SpikeTools {

  @Tool(name = "echo", description = "Returns its input")
  public String echo(@ToolArg(name = "text") String text) {
    return text;
  }
}
