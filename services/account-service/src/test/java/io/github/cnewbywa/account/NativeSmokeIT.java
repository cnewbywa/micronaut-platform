package io.github.cnewbywa.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cnewbywa.platform.test.FakeCollector;
import io.github.cnewbywa.platform.test.FakeIdentityProvider;
import io.github.cnewbywa.platform.test.SharedPostgres;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Starts the native binary against a real database and a fake identity provider, and signs in. This
 * covers token validation, Flyway, Micronaut Data and the export of traces and metrics in the
 * native image. Runs only with the native profile.
 */
@Tag("native")
@EnabledIfSystemProperty(named = "native.binary", matches = ".+")
class NativeSmokeIT {

  @Test
  @DisplayName("the native binary migrates, validates a token and creates the profile")
  void startsAndAnswers() throws IOException, InterruptedException {
    int port;
    try (var socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    var database = SharedPostgres.newDatabase("account_native");
    try (var identity = new FakeIdentityProvider("account-service");
        var collector = new FakeCollector();
        var client = HttpClient.newHttpClient()) {
      var builder = new ProcessBuilder(System.getProperty("native.binary")).inheritIO();
      var env = builder.environment();
      env.put("MICRONAUT_SERVER_PORT", Integer.toString(port));
      env.put("ACCOUNT_DB_URL", database.get("datasources.default.url"));
      env.put("ACCOUNT_DB_USER", database.get("datasources.default.username"));
      env.put("ACCOUNT_DB_PASSWORD", database.get("datasources.default.password"));
      var identityProperties = identity.properties();
      env.put(
          "KEYCLOAK_JWKS_URL",
          identityProperties.get("micronaut.security.token.jwt.signatures.jwks.keycloak.url"));
      env.put(
          "KEYCLOAK_ISSUER",
          identityProperties.get("micronaut.security.token.jwt.claims-validators.issuer"));
      env.putAll(collector.environment());
      var process = builder.start();
      try {
        var base = URI.create("http://localhost:" + port);
        assertThat(await(client, base.resolve("/health"), null, 200, process)).contains("UP");

        var token = identity.token(UUID.randomUUID(), "Anne", "user");
        assertThat(await(client, base.resolve("/api/accounts/me"), token, 200, process))
            .contains("\"handle\":\"anne\"");
        assertThat(await(client, base.resolve("/api/accounts/me"), null, 401, process)).isNotNull();
        assertThat(runHealthcheck(port)).isZero();
        assertThat(collector.await()).contains("/v1/traces", "/v1/metrics");
      } finally {
        process.destroy();
      }
    }
  }

  private static int runHealthcheck(int port) throws IOException, InterruptedException {
    var builder =
        new ProcessBuilder(System.getProperty("native.binary"), "--healthcheck").inheritIO();
    builder.environment().put("MICRONAUT_SERVER_PORT", Integer.toString(port));
    var process = builder.start();
    if (!process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
      process.destroyForcibly();
      throw new AssertionError("the --healthcheck run did not finish within 30 seconds");
    }
    return process.exitValue();
  }

  private static String await(
      HttpClient client, URI uri, @Nullable String token, int status, Process process)
      throws InterruptedException {
    var deadline = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(deadline) && process.isAlive()) {
      try {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5));
        if (token != null) {
          request.header("Authorization", "Bearer " + token);
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == status) {
          return response.body();
        }
        if (status != 200 || response.statusCode() != 503) {
          throw new AssertionError(
              uri + " answered " + response.statusCode() + ": " + response.body());
        }
        Thread.sleep(100); // up but not ready yet
      } catch (IOException notYetListening) {
        Thread.sleep(100);
      }
    }
    throw new AssertionError("no " + status + " response from " + uri);
  }
}
