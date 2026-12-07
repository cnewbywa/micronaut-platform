package io.github.cnewbywa.bff;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.cnewbywa.platform.test.SharedValkey;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BffTest implements TestPropertyProvider {

  private final FakeOidc oidc = new FakeOidc();
  private final List<String> backendCalls = new ArrayList<>();
  private final HttpServer backend = backend();

  @Inject EmbeddedServer server;

  private HttpServer backend() {
    try {
      var http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      http.createContext(
          "/",
          x -> {
            backendCalls.add(
                x.getRequestMethod()
                    + " "
                    + x.getRequestURI()
                    + " "
                    + x.getRequestHeaders().getFirst("Authorization")
                    + " cookie="
                    + x.getRequestHeaders().getFirst("Cookie")
                    + " body="
                    + new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            var bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(
                x.getRequestURI().getPath().endsWith("/missing") ? 404 : 200, bytes.length);
            x.getResponseBody().write(bytes);
            x.close();
          });
      http.start();
      return http;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public Map<String, String> getProperties() {
    return Map.of(
        "micronaut.security.oauth2.clients.keycloak.openid.issuer",
        oidc.issuer(),
        "micronaut.security.oauth2.clients.keycloak.client-secret",
        "test-secret",
        "micronaut.session.http.cookie-secure",
        "false",
        "redis.uri",
        SharedValkey.uri(),
        "bff.services.accounts.url",
        "http://127.0.0.1:" + backend.getAddress().getPort());
  }

  @BeforeEach
  void reset() {
    backendCalls.clear();
    oidc.grants.clear();
    oidc.lifetimeSeconds = 300;
    oidc.refreshStatus = 200;
    oidc.exchangeStatus = 200;
    oidc.refreshDelayMillis = 0;
    oidc.refusedSubjectToken = "";
  }

  @AfterAll
  void stop() {
    backend.stop(0);
    oidc.close();
  }

  private Browser browser() {
    return new Browser("http://localhost:" + server.getPort());
  }

  @Test
  @DisplayName("nobody signed in: 401, and health stays open")
  void anonymous() throws Exception {
    try (var browser = browser()) {
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(401);
      assertThat(browser.send("GET", "/health", null).statusCode()).isEqualTo(200);
      assertThat(backendCalls).isEmpty();
    }
  }

  @Test
  @DisplayName("sign-in uses PKCE and gives the browser a session cookie, no token")
  void signIn() throws Exception {
    try (var browser = browser()) {
      browser.signIn();

      var session = browser.send("GET", "/api/session", null);
      assertThat(session.statusCode()).as(session.body()).isEqualTo(200);
      assertThat(session.body()).contains("anne").doesNotContain("access-1");
      assertThat(browser.cookies).containsKey("SESSION");
      assertThat(browser.cookies.values()).noneMatch(v -> v.contains("access-1"));
      assertThat(oidc.grants.getFirst()).containsKey("code_verifier");
    }
  }

  @Test
  @DisplayName("API calls carry a token exchanged for the target service, never the cookie")
  void proxies() throws Exception {
    try (var browser = browser()) {
      browser.signIn();

      var get = browser.send("GET", "/api/accounts/me?x=a%20b", null);
      var put =
          browser.send(
              "PUT",
              "/api/accounts/me",
              "{\"n\":1}",
              "Content-Type",
              "application/json",
              "X-CSRF",
              "1",
              "Authorization",
              "Bearer from-the-browser");
      var missing = browser.send("GET", "/api/accounts/missing", null);

      assertThat(get.body()).isEqualTo("{\"ok\":true}");
      assertThat(put.statusCode()).isEqualTo(200);
      assertThat(missing.statusCode()).isEqualTo(404);
      assertThat(backendCalls.get(0))
          .isEqualTo(
              "GET /api/accounts/me?x=a%20b Bearer for-account-service-from-access-1 cookie=null body=");
      assertThat(backendCalls.get(1))
          .isEqualTo(
              "PUT /api/accounts/me Bearer for-account-service-from-access-1 cookie=null body={\"n\":1}");
    }
  }

  @Test
  @DisplayName("an access token about to expire is refreshed once and kept in the session")
  void refreshes() throws Exception {
    oidc.lifetimeSeconds = 1;
    try (var browser = browser()) {
      browser.signIn();

      browser.send("GET", "/api/accounts/me", null);
      browser.send("GET", "/api/accounts/me", null);

      assertThat(backendCalls).allMatch(c -> c.contains("for-account-service-from-access-2"));
      assertThat(oidc.grantTypes()).filteredOn("refresh_token"::equals).hasSize(1);
    }
  }

  @Test
  @DisplayName("parallel calls on an expired token refresh it once and all succeed")
  void refreshesOnceInParallel() throws Exception {
    oidc.lifetimeSeconds = 1;
    oidc.refreshDelayMillis = 300;
    try (var browser = browser();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
      browser.signIn();

      var calls = new ArrayList<java.util.concurrent.Future<Integer>>();
      for (int i = 0; i < 4; i++) {
        calls.add(pool.submit(() -> browser.send("GET", "/api/accounts/me", null).statusCode()));
      }
      for (var call : calls) {
        assertThat(call.get()).isEqualTo(200);
      }

      assertThat(oidc.grantTypes()).filteredOn("refresh_token"::equals).hasSize(1);
      assertThat(backendCalls).hasSize(4).allMatch(c -> c.contains("from-access-2"));
    }
  }

  @Test
  @DisplayName("only a rejected refresh asks for a new sign-in; provider trouble does not")
  void providerFailures() throws Exception {
    oidc.lifetimeSeconds = 1;
    try (var browser = browser()) {
      browser.signIn();

      oidc.refreshStatus = 500;
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(503);
      oidc.refreshStatus = 200;
      oidc.exchangeStatus = 403;
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(502);
      oidc.exchangeStatus = 500;
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(503);
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
      oidc.exchangeStatus = 403;
      oidc.refreshStatus = 400;
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(401);
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);

      assertThat(backendCalls).isEmpty();
    }
  }

  @Test
  @DisplayName("a refused exchange is retried with a refreshed token")
  void retriesRefusedExchange() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      oidc.refusedSubjectToken = "access-1";

      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(200);
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(200);

      assertThat(backendCalls).hasSize(2).allMatch(c -> c.contains("from-access-2"));
      assertThat(oidc.grantTypes()).filteredOn("refresh_token"::equals).hasSize(1);
    }
  }

  @Test
  @DisplayName("a session the provider has ended answers 401 and is signed out")
  void sessionEndedAtProvider() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      oidc.refusedSubjectToken = "access-1";
      oidc.refreshStatus = 400;

      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(401);
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
      assertThat(backendCalls).isEmpty();
    }
  }

  @Test
  @DisplayName("changing requests need the CSRF header and must not come from another site")
  void csrf() throws Exception {
    try (var browser = browser()) {
      browser.signIn();

      assertThat(browser.send("PUT", "/api/accounts/me", "{}").statusCode()).isEqualTo(403);
      assertThat(
              browser
                  .send(
                      "POST",
                      "/api/accounts/x",
                      "{}",
                      "X-CSRF",
                      "1",
                      "Sec-Fetch-Site",
                      "cross-site")
                  .statusCode())
          .isEqualTo(403);
      assertThat(backendCalls).isEmpty();
    }
  }

  @Test
  @DisplayName("unknown services and dot segments are not forwarded")
  void refuses() throws Exception {
    try (var browser = browser()) {
      browser.signIn();

      assertThat(browser.send("GET", "/api/nothing/here", null).statusCode()).isEqualTo(404);
      for (var path :
          new String[] {
            "/api/accounts/%2e%2e/admin",
            "/api/accounts/a/%2E%2E/%2E%2E/x",
            "/api/accounts/%2e%2e%2fadmin"
          }) {
        assertThat(browser.send("GET", path, null).statusCode())
            .as(path)
            .isGreaterThanOrEqualTo(400);
      }
      assertThat(backendCalls).isEmpty();
    }
  }

  @Test
  @DisplayName("after logout the session cookie is worth nothing")
  void logout() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      var stolen = browser.cookies.get("SESSION");

      var out =
          browser.send("POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
      assertThat(out.statusCode()).as(out.body()).isLessThan(400);
      browser.cookies.put("SESSION", stolen);

      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }
}
