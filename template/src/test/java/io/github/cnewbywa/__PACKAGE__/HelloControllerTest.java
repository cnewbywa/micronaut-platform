package io.github.cnewbywa.__PACKAGE__;

import static org.assertj.core.api.Assertions.assertThat;

import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@MicronautTest
class HelloControllerTest {

  @Inject EmbeddedServer server;

  @Test
  @DisplayName("GET /hello returns the greeting")
  void returnsGreeting() throws IOException, InterruptedException {
    var response = get("/hello");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"service\":\"__NAME__\"", "\"message\":\"hello\"");
  }

  @Test
  @DisplayName("GET /health reports UP")
  void isHealthy() throws IOException, InterruptedException {
    assertThat(get("/health").body()).contains("\"status\":\"UP\"");
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      var request = HttpRequest.newBuilder(server.getURI().resolve(path)).build();
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
