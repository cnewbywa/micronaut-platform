package io.github.cnewbywa.__PACKAGE__;

import static org.assertj.core.api.Assertions.assertThat;

import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.ServerSocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@MicronautTest
class HealthcheckTest {

  @Inject EmbeddedServer server;

  @Test
  @DisplayName("succeeds while the service reports healthy")
  void healthy() {
    assertThat(Healthcheck.check(server.getPort())).isZero();
  }

  @Test
  @DisplayName("fails when nothing is listening")
  void unreachable() throws IOException {
    int freePort;
    try (var socket = new ServerSocket(0)) {
      freePort = socket.getLocalPort();
    }
    assertThat(Healthcheck.check(freePort)).isOne();
  }
}
