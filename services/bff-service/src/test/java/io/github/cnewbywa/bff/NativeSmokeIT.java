package io.github.cnewbywa.bff;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.cnewbywa.platform.test.FakeCollector;
import io.github.cnewbywa.platform.test.SharedValkey;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Starts the native binary against a real Valkey and a fake identity provider, signs in and calls
 * an API through it. This covers the OpenID flow, the session's serialization and token exchange in
 * the native image, and the export of traces and metrics. Runs only with the native profile.
 */
@Tag("native")
@EnabledIfSystemProperty(named = "native.binary", matches = ".+")
class NativeSmokeIT {

  @Test
  @DisplayName(
      "the native binary signs in, refreshes, proxies with an exchanged token and logs out")
  void signsInAndProxies() throws IOException, InterruptedException {
    int port;
    try (var socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    var traceparents = new CopyOnWriteArrayList<String>();
    var backend = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    backend.createContext(
        "/",
        x -> {
          traceparents.add(String.valueOf(x.getRequestHeaders().getFirst("traceparent")));
          var bytes =
              String.valueOf(x.getRequestHeaders().getFirst("Authorization"))
                  .getBytes(StandardCharsets.UTF_8);
          x.sendResponseHeaders(200, bytes.length);
          x.getResponseBody().write(bytes);
          x.close();
        });
    backend.start();
    try (var oidc = new FakeOidc();
        var collector = new FakeCollector();
        var browser = new Browser("http://localhost:" + port)) {
      oidc.lifetimeSeconds = 1; // so the first API call has to refresh and rewrite the session
      var builder = new ProcessBuilder(System.getProperty("native.binary")).inheritIO();
      var env = builder.environment();
      env.put("MICRONAUT_SERVER_PORT", Integer.toString(port));
      env.put("KEYCLOAK_ISSUER", oidc.issuer());
      env.put("BFF_CLIENT_SECRET", "test-secret");
      env.put("BFF_COOKIE_SECURE", "false");
      env.put("VALKEY_URI", SharedValkey.uri());
      env.put("ACCOUNT_SERVICE_URL", "http://127.0.0.1:" + backend.getAddress().getPort());
      env.putAll(collector.environment());
      var process = builder.start();
      try {
        awaitHealth(browser, process);
        browser.signIn();

        var session = browser.send("GET", "/api/session", null);
        assertThat(session.statusCode()).as(session.body()).isEqualTo(200);
        assertThat(session.body()).contains("anne");
        assertThat(browser.send("GET", "/api/accounts/me", null).body())
            .isEqualTo("Bearer for-account-service-from-access-2");
        var browserTrace = "4bf92f3577b34da6a3ce929d0e0e4736";
        var traced =
            browser.send(
                "GET",
                "/api/accounts/me",
                null,
                "traceparent",
                "00-" + browserTrace + "-00f067aa0ba902b7-01");
        assertThat(traced.body()).isEqualTo("Bearer for-account-service-from-access-2");
        // The proxy's calls carry the BFF's own trace.
        assertThat(List.copyOf(traceparents))
            .allMatch(value -> value.startsWith("00-") && !value.contains(browserTrace));
        assertThat(collector.await()).contains("/v1/traces", "/v1/metrics");
        var stolen = java.util.Objects.requireNonNull(browser.cookies.get("SESSION"));
        browser.send("POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
        assertThat(oidc.ended)
            .extracting(form -> form.get("refresh_token"))
            .containsExactly("refresh-2");
        browser.cookies.put("SESSION", stolen);
        assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(401);
        var again =
            browser.send(
                "POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
        assertThat(again.body()).contains("endSessionUrl", "/end-session?client_id=platform-bff");
        assertThat(runHealthcheck(port)).isZero();
      } finally {
        process.destroy();
        var stopped = process.waitFor(20, TimeUnit.SECONDS);
        if (!stopped) {
          process.destroyForcibly();
        }
        assertThat(stopped).as("the binary stops when asked to").isTrue();
      }
    } finally {
      backend.stop(0);
    }
  }

  private static void awaitHealth(Browser browser, Process process) throws InterruptedException {
    var deadline = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(deadline) && process.isAlive()) {
      try {
        if (browser.send("GET", "/health", null).statusCode() == 200) {
          return;
        }
      } catch (IOException notYetListening) {
        // try again
      }
      Thread.sleep(100);
    }
    throw new AssertionError("the service did not become healthy");
  }

  private static int runHealthcheck(int port) throws IOException, InterruptedException {
    var builder =
        new ProcessBuilder(System.getProperty("native.binary"), "--healthcheck").inheritIO();
    builder.environment().put("MICRONAUT_SERVER_PORT", Integer.toString(port));
    var process = builder.start();
    if (!process.waitFor(30, TimeUnit.SECONDS)) {
      process.destroyForcibly();
      throw new AssertionError("the --healthcheck run did not finish within 30 seconds");
    }
    return process.exitValue();
  }
}
