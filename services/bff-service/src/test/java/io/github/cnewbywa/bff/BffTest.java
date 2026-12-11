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
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BffTest implements TestPropertyProvider {

  private final FakeOidc oidc = new FakeOidc();
  private final List<String> backendCalls = new CopyOnWriteArrayList<>();
  private final List<Map<String, String>> backendHeaders = new CopyOnWriteArrayList<>();
  private volatile long backendDelayMillis;
  private final HttpServer backend = backend();

  @Inject EmbeddedServer server;

  private HttpServer backend() {
    try {
      var http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      http.createContext(
          "/",
          x -> {
            var headers = new HashMap<String, String>();
            x.getRequestHeaders()
                .forEach((k, v) -> headers.put(k.toLowerCase(Locale.ROOT), v.getFirst()));
            backendHeaders.add(headers);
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
            sleep(backendDelayMillis);
            var bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            var html = x.getRequestURI().getPath().endsWith("/html");
            x.getResponseHeaders().add("Content-Type", html ? "text/html" : "application/json");
            x.getResponseHeaders().add("Set-Cookie", "backend=1");
            x.getResponseHeaders().add("Location", "http://elsewhere.example/");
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

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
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
        "http://127.0.0.1:" + backend.getAddress().getPort(),
        "bff.services.gone.url",
        "http://127.0.0.1:1",
        "bff.services.gone.audience",
        "gone-service");
  }

  @BeforeEach
  void reset() {
    backendCalls.clear();
    backendHeaders.clear();
    oidc.grants.clear();
    oidc.lifetimeSeconds = 300;
    oidc.refreshStatus = 200;
    oidc.exchangeStatus = 200;
    oidc.refreshDelayMillis = 0;
    oidc.refusedSubjectToken = "";
    oidc.ended.clear();
    oidc.endStatus = 204;
    oidc.endError = "";
    oidc.withoutRefreshToken = false;
    backendDelayMillis = 0;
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
  @DisplayName("a trace starts at the BFF: the browser's trace headers do not reach the backend")
  void tracePropagation() throws Exception {
    var browserTrace = "4bf92f3577b34da6a3ce929d0e0e4736";
    try (var browser = browser()) {
      browser.signIn();

      var answer =
          browser.send(
              "GET",
              "/api/accounts/things",
              null,
              "traceparent",
              "00-" + browserTrace + "-00f067aa0ba902b7-00",
              "tracestate",
              "vendor=value",
              "baggage",
              "tenant=other");

      assertThat(answer.statusCode()).isEqualTo(200);
      var forwarded = backendHeaders.getFirst();
      assertThat(forwarded).doesNotContainKeys("tracestate", "baggage");
      // Its own trace, and sampled although the browser asked for the opposite.
      assertThat(forwarded.get("traceparent"))
          .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[13]")
          .doesNotContain(browserTrace);
    }
  }

  @Test
  @DisplayName("POST, PATCH and DELETE are forwarded, with only the allowed headers")
  void otherMethodsAndHeaders() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      var headers =
          new String[] {
            "X-CSRF", "1", "Content-Type", "application/json", "Accept", "application/json",
            "Accept-Language", "fi", "X-Request-Id", "req-1", "X-Forwarded-For", "203.0.113.9",
            "X-Other", "no"
          };

      for (var method : new String[] {"POST", "PATCH", "DELETE"}) {
        var answer = browser.send(method, "/api/accounts/things", "{}", headers);
        assertThat(answer.statusCode()).as(method).isEqualTo(200);
        assertThat(answer.headers().allValues("Set-Cookie")).noneMatch(c -> c.contains("backend"));
        assertThat(answer.headers().firstValue("Location")).isEmpty();
      }
      assertThat(browser.send("POST", "/api/accounts/empty", null, "X-CSRF", "1").statusCode())
          .isEqualTo(200);

      assertThat(backendCalls).hasSize(4);
      assertThat(backendHeaders.getFirst())
          .containsEntry("content-type", "application/json")
          .containsEntry("accept-language", "fi")
          .containsEntry("x-request-id", "req-1")
          .doesNotContainKeys("x-csrf", "x-forwarded-for", "x-other", "cookie");
    }
  }

  @Test
  @DisplayName("a backend answer can not run in the browser; an unreachable backend is 502")
  void backendAnswers() throws Exception {
    try (var browser = browser()) {
      browser.signIn();

      var json = browser.send("GET", "/api/accounts/me", null);
      var html = browser.send("GET", "/api/accounts/html", null);

      assertThat(json.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
      assertThat(json.headers().firstValue("Content-Disposition")).isEmpty();
      assertThat(html.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
      assertThat(html.headers().firstValue("Content-Disposition")).hasValue("attachment");
      assertThat(browser.send("GET", "/api/gone/x", null).statusCode()).isEqualTo(502);
    }
  }

  @Test
  @DisplayName("a session id planted before sign-in is worth nothing afterwards")
  void noSessionFixation() throws Exception {
    try (var attacker = browser();
        var victim = browser()) {
      attacker.signIn();
      var planted = Objects.requireNonNull(attacker.cookies.get("SESSION"));
      victim.cookies.put("SESSION", planted);

      victim.signIn();

      assertThat(victim.cookies.get("SESSION")).isNotNull().isNotEqualTo(planted);
      assertThat(victim.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
      assertThat(attacker.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }

  @Test
  @DisplayName("CSRF: wrong value, same-site, other methods and logout are refused")
  void csrfVariants() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      var path = "/api/accounts/me";

      assertThat(browser.send("PUT", path, "{}", "X-CSRF", "yes").statusCode()).isEqualTo(403);
      assertThat(
              browser
                  .send("PUT", path, "{}", "X-CSRF", "1", "Sec-Fetch-Site", "same-site")
                  .statusCode())
          .isEqualTo(403);
      assertThat(browser.send("DELETE", path, null).statusCode()).isEqualTo(403);
      assertThat(browser.send("PATCH", path, "{}").statusCode()).isEqualTo(403);
      assertThat(
              browser
                  .send("POST", "/logout", "{}", "Content-Type", "application/json")
                  .statusCode())
          .isEqualTo(403);
      assertThat(backendCalls).isEmpty();
      for (var site : new String[] {"same-origin", "none"}) {
        var ok = browser.send("PUT", path, "{}", "X-CSRF", "1", "Sec-Fetch-Site", site);
        assertThat(ok.statusCode()).as(site).isEqualTo(200);
      }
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
        assertThat(browser.send("GET", path, null).statusCode()).as(path).isEqualTo(400);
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

      var forged = browser.send("POST", "/logout", "{}", "Content-Type", "application/json");
      assertThat(forged.statusCode()).isEqualTo(403);
      assertThat(oidc.ended).as("a forged logout ends nothing at the provider").isEmpty();
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);

      var out =
          browser.send("POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
      assertThat(out.statusCode()).as(out.body()).isLessThan(400);
      browser.cookies.put("SESSION", stolen);

      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }

  private static void assertRedirected(HttpResponse<String> out) {
    assertThat(out.statusCode()).as(out.body()).isBetween(300, 399);
    assertThat(out.headers().firstValue("Location")).isPresent();
    assertThat(out.body()).doesNotContain("endSessionUrl");
  }

  private void assertSentToProvider(HttpResponse<String> out) {
    assertThat(out.statusCode()).as(out.body()).isEqualTo(200);
    assertThat(out.headers().firstValue("Location")).isEmpty();
    assertThat(out.body())
        .contains("\"endSessionUrl\":\"" + oidc.issuer() + "/end-session?client_id=platform-bff")
        .contains("&post_logout_redirect_uri=https%3A%2F%2Fapp.localtest.me%2F\"");
  }

  private HttpResponse<String> logOut(Browser browser) throws Exception {
    return browser.send("POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
  }

  @Test
  @DisplayName("logout ends the session at the provider, with the newest refresh token")
  void logoutAtProvider() throws Exception {
    oidc.lifetimeSeconds = 1; // so the API call refreshes, which rotates the refresh token
    try (var browser = browser()) {
      browser.signIn();
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(200);

      assertRedirected(logOut(browser));

      assertThat(oidc.ended)
          .containsExactly(
              Map.of(
                  "refresh_token", "refresh-2",
                  "client_id", "platform-bff",
                  "client_secret", "test-secret"));
    }
  }

  @Test
  @DisplayName("if the provider can not end its session, the person is told and stays signed in")
  void providerCanNotEnd() throws Exception {
    try (var browser = browser()) {
      browser.signIn();
      for (var answer : new Object[][] {{500, "server_error"}, {400, "invalid_request"}}) {
        oidc.endStatus = (int) answer[0];
        oidc.endError = (String) answer[1];

        assertThat(logOut(browser).statusCode()).as("%s", answer[1]).isEqualTo(503);
        assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
      }

      oidc.endStatus = 204;
      assertThat(logOut(browser).statusCode()).isLessThan(400);
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }

  @Test
  @DisplayName("a session the provider has already ended can still be logged out of")
  void alreadyEndedAtProvider() throws Exception {
    oidc.endStatus = 400;
    oidc.endError = "invalid_grant";
    try (var browser = browser()) {
      browser.signIn();

      assertThat(logOut(browser).statusCode()).isLessThan(400);

      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }

  @Test
  @DisplayName("a session without a refresh token can still be logged out of")
  void logoutWithoutRefreshToken() throws Exception {
    oidc.withoutRefreshToken = true;
    try (var browser = browser()) {
      browser.signIn();

      assertSentToProvider(logOut(browser));

      assertThat(oidc.ended).isEmpty();
      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
    }
  }

  @Test
  @DisplayName(
      "the way back from the provider is the configured address, whatever the request says")
  void returnAddressIsConfigured() throws Exception {
    try (var browser = browser()) {
      assertSentToProvider(
          browser.send(
              "POST",
              "/logout",
              "{}",
              "X-CSRF",
              "1",
              "Content-Type",
              "application/json",
              "X-Forwarded-Host",
              "elsewhere.example",
              "X-Forwarded-Proto",
              "http"));
    }
  }

  @Test
  @DisplayName("logout without a session succeeds and asks nothing of the provider")
  void logoutWithoutSession() throws Exception {
    try (var browser = browser()) {
      assertSentToProvider(logOut(browser));
      assertThat(oidc.ended).isEmpty();

      browser.signIn();
      var stolen = Objects.requireNonNull(browser.cookies.get("SESSION"));
      assertRedirected(logOut(browser));
      oidc.ended.clear();
      browser.cookies.put("SESSION", stolen);

      assertSentToProvider(logOut(browser)); // a repeated logout
      assertThat(oidc.ended).isEmpty();
    }
  }

  @Test
  @DisplayName("a call still running at logout does not bring the session back")
  void logoutDuringCall() throws Exception {
    backendDelayMillis = 1500;
    logsOutWhileRunning(() -> !backendCalls.isEmpty());
  }

  @Test
  @DisplayName("a token refresh still running at logout does not bring the session back")
  void logoutDuringRefresh() throws Exception {
    oidc.lifetimeSeconds = 1;
    oidc.refreshDelayMillis = 1500;
    logsOutWhileRunning(() -> oidc.grantTypes().contains("refresh_token"));
  }

  private void logsOutWhileRunning(BooleanSupplier underWay) throws Exception {
    try (var browser = browser();
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
      browser.signIn();
      var stolen = Objects.requireNonNull(browser.cookies.get("SESSION"));
      var call = pool.submit(() -> browser.send("GET", "/api/accounts/me", null).statusCode());
      var deadline = System.nanoTime() + 5_000_000_000L;
      while (!underWay.getAsBoolean() && System.nanoTime() < deadline) {
        sleep(20);
      }

      var out =
          browser.send("POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
      assertThat(out.statusCode()).as(out.body()).isLessThan(400);
      assertThat(call.isDone()).as("logged out while the call was running").isFalse();
      assertThat(call.get()).isEqualTo(200);
      browser.cookies.put("SESSION", stolen);

      assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
      assertThat(browser.send("GET", "/api/accounts/me", null).statusCode()).isEqualTo(401);
    }
  }
}
