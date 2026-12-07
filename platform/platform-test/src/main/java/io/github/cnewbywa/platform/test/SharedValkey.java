package io.github.cnewbywa.platform.test;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** One Valkey container for the whole test run. */
public final class SharedValkey {

  /** Same version as Compose: shared components use one version everywhere. */
  static final String IMAGE = "valkey/valkey:9.2.1";

  private static final int PORT = 6379;

  private static final GenericContainer<?> CONTAINER =
      new GenericContainer<>(DockerImageName.parse(IMAGE)).withExposedPorts(PORT);

  static {
    CONTAINER.start();
  }

  private SharedValkey() {}

  /** A {@code redis://} address of the container. */
  public static String uri() {
    return "redis://" + CONTAINER.getHost() + ":" + CONTAINER.getMappedPort(PORT);
  }
}
