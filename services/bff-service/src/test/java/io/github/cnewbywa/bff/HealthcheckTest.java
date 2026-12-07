package io.github.cnewbywa.bff;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.cnewbywa.platform.test.SharedValkey;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HealthcheckTest implements TestPropertyProvider {

  @Override
  public Map<String, String> getProperties() {
    return Map.of(
        "redis.uri",
        SharedValkey.uri(),
        "micronaut.security.oauth2.clients.keycloak.client-secret",
        "test-secret");
  }

  @Inject EmbeddedServer server;

  @Test
  @DisplayName("succeeds while the service reports healthy")
  void healthy() {
    assertThat(Healthcheck.check(server.getPort())).isZero();
  }

  @Test
  @DisplayName("the --healthcheck argument checks the configured port")
  void argument() {
    var environment = Map.of("MICRONAUT_SERVER_PORT", Integer.toString(server.getPort()));

    assertThat(Healthcheck.run(new String[] {"--healthcheck"}, environment)).hasValue(0);
  }

  @Test
  @DisplayName("other arguments start the service normally")
  void noArgument() {
    assertThat(Healthcheck.run(new String[0], Map.of())).isEmpty();
    assertThat(Healthcheck.run(new String[] {"--other"}, Map.of())).isEmpty();
  }

  @Test
  @DisplayName("fails when the service answers that it is down")
  void down() throws IOException {
    var down = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    down.createContext(
        "/health",
        exchange -> {
          exchange.sendResponseHeaders(503, -1);
          exchange.close();
        });
    down.start();
    try {
      assertThat(Healthcheck.check(down.getAddress().getPort())).isOne();
    } finally {
      down.stop(0);
    }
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
