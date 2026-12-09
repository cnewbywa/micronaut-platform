package io.github.cnewbywa.bff.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.serde.ObjectMapper;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenClientTest {

  private HttpServer server;
  private String issuer;
  private volatile @Nullable String endpoint;
  private volatile int status = 204;
  private volatile String body = "";
  private volatile String tokenRequest = "";

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    issuer = "http://127.0.0.1:" + server.getAddress().getPort();
    endpoint = issuer + "/end";
    server.createContext("/.well-known/openid-configuration", x -> answer(x, 200, discovery()));
    server.createContext(
        "/token",
        x -> {
          tokenRequest = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          answer(x, 200, "{\"access_token\":\"next\"}");
        });
    server.createContext("/end", x -> answer(x, status, body));
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  private String discovery() {
    var end = endpoint == null ? "" : ",\"end_session_endpoint\":\"" + endpoint + "\"";
    return "{\"token_endpoint\":\"" + issuer + "/token\"" + end + "}";
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private TokenClient client() {
    return new TokenClient(ObjectMapper.getDefault(), issuer, "platform-bff", "secret", "platform");
  }

  @Test
  @DisplayName("an exchange asks for the service first and then for the app")
  void exchangeAudiences() {
    try (var client = closing(client())) {
      client.value.exchange("tok", "account-service");
    }
    assertThat(tokenRequest.split("&"))
        .contains("audience=account-service", "audience=platform", "subject_token=tok")
        .containsSubsequence("audience=account-service", "audience=platform")
        .filteredOn(p -> p.startsWith("audience="))
        .hasSize(2);

    try (var other =
        closing(
            new TokenClient(
                ObjectMapper.getDefault(), issuer, "other-bff", "secret", "other app/1"))) {
      other.value.exchange("tok", "svc");
    }
    assertThat(tokenRequest.split("&"))
        .containsSubsequence("audience=svc", "audience=other+app%2F1")
        .doesNotContain("audience=platform");
  }

  @Test
  @DisplayName("a refresh asks for no audience")
  void refreshAudiences() {
    try (var client = closing(client())) {
      client.value.refresh("r");
    }
    assertThat(tokenRequest).doesNotContain("audience");
  }

  @Test
  @DisplayName("success, and a token the provider does not know, count as ended")
  void ended() {
    try (var client = closing(client())) {
      for (var code : new int[] {200, 204}) {
        status = code;
        assertThatCode(() -> client.value.endSession("refresh")).doesNotThrowAnyException();
      }
      status = 400;
      body = "{\"error\":\"invalid_grant\"}";
      assertThatCode(() -> client.value.endSession("refresh")).doesNotThrowAnyException();
    }
  }

  @Test
  @DisplayName("any other answer is a failure")
  void failed() {
    var answers =
        new Object[][] {
          {400, "{\"error\":\"invalid_request\"}"},
          {400, "{\"error\":\"x\",\"error_description\":\"invalid_grant\"}"},
          {400, "<html>\"invalid_grant\"</html>"},
          {401, "{\"error\":\"unauthorized_client\"}"},
          {403, ""},
          {500, ""}
        };
    try (var client = closing(client())) {
      for (var answer : answers) {
        status = (int) answer[0];
        body = (String) answer[1];
        assertThatThrownBy(() -> client.value.endSession("refresh"))
            .as("%s %s", status, body)
            .isInstanceOf(TokenException.class);
      }
    }
  }

  @Test
  @DisplayName("a provider that cannot be reached is a failure")
  void unreachable() {
    endpoint = "http://127.0.0.1:1/end";
    try (var client = closing(client())) {
      assertThatThrownBy(() -> client.value.endSession("refresh"))
          .isInstanceOf(TokenException.class);
    }
  }

  @Test
  @DisplayName("without an end_session_endpoint only ending fails, not refresh")
  void noEndpoint() {
    endpoint = null;
    try (var client = closing(client())) {
      assertThat(client.value.refresh("refresh").accessToken()).isEqualTo("next");
      assertThatThrownBy(() -> client.value.endSession("refresh"))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining("end_session_endpoint");
    }
  }

  private record Closing(TokenClient value) implements AutoCloseable {
    @Override
    public void close() {
      value.close();
    }
  }

  private static Closing closing(TokenClient client) {
    return new Closing(client);
  }
}
