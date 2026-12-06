package io.github.cnewbywa.platform.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@MicronautTest
class CoreStarterTest {

  @Inject EmbeddedServer server;

  @Test
  @DisplayName("a request without an id gets one, visible to the handler and echoed back")
  void generatesRequestId() throws IOException, InterruptedException {
    var response = get("/probe/id", null);

    var echoed = response.headers().firstValue("X-Request-Id").orElseThrow();
    assertThat(echoed).hasSize(36);
    assertThat(response.body()).isEqualTo(echoed);
  }

  @Test
  @DisplayName("a safe incoming request id is kept")
  void keepsSafeRequestId() throws IOException, InterruptedException {
    var response = get("/probe/id", "client-supplied-123");

    assertThat(response.headers().firstValue("X-Request-Id")).contains("client-supplied-123");
    assertThat(response.body()).isEqualTo("client-supplied-123");
  }

  @Test
  @DisplayName("an unsafe incoming request id is replaced")
  void replacesUnsafeRequestId() throws IOException, InterruptedException {
    var response = get("/probe/id", "bad id\twith spaces");

    assertThat(response.headers().firstValue("X-Request-Id").orElseThrow())
        .doesNotContain("spaces")
        .hasSize(36);
  }

  @Test
  @DisplayName("validation errors are RFC 9457 problem details")
  void validationProblem() throws IOException, InterruptedException {
    var response = get("/probe/positive?n=0", null);

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.headers().firstValue("Content-Type").orElseThrow())
        .startsWith("application/problem+json");
    assertThat(response.body()).contains("\"status\":400", "\"title\"");
  }

  @Test
  @DisplayName("an unknown path is a 404 problem detail")
  void notFoundProblem() throws IOException, InterruptedException {
    var response = get("/nothing-here", null);

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.headers().firstValue("Content-Type").orElseThrow())
        .startsWith("application/problem+json");
  }

  private HttpResponse<String> get(String path, @Nullable String requestId)
      throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      var builder = HttpRequest.newBuilder(server.getURI().resolve(path));
      if (requestId != null) {
        builder.header("X-Request-Id", requestId);
      }
      return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
