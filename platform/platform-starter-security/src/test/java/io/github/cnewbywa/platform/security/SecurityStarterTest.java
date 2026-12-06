package io.github.cnewbywa.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cnewbywa.platform.test.FakeIdentityProvider;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.authentication.Authentication;
import io.micronaut.security.rules.SecurityRule;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SecurityStarterTest implements TestPropertyProvider {

  private static final FakeIdentityProvider IDP = new FakeIdentityProvider();

  @Controller("/secure")
  static class SecureController {
    @Get("/me")
    @Secured(SecurityRule.IS_AUTHENTICATED)
    String me(Authentication authentication) {
      return authentication.getName()
          + ":"
          + authentication.getAttributes().get("preferred_username");
    }

    @Get("/admin")
    @Secured("app-admin")
    String admin() {
      return "admin";
    }
  }

  @Inject EmbeddedServer server;

  @Override
  public Map<String, String> getProperties() {
    return IDP.properties();
  }

  @AfterAll
  static void stop() {
    IDP.close();
  }

  @Test
  @DisplayName("a valid token reaches the handler with the subject and username")
  void validToken() throws Exception {
    var subject = UUID.randomUUID();
    var response = get("/secure/me", IDP.token(subject, "anne"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(subject + ":anne");
  }

  @Test
  @DisplayName("no token is 401")
  void noToken() throws Exception {
    assertThat(get("/secure/me", null).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("a token for another audience is 401")
  void wrongAudience() throws Exception {
    var token =
        IDP.sign(
            UUID.randomUUID(), "anne", "other-service", issuerOf(), Instant.now().plusSeconds(60));

    assertThat(get("/secure/me", token).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("a token from another issuer is 401")
  void wrongIssuer() throws Exception {
    var token =
        IDP.sign(
            UUID.randomUUID(),
            "anne",
            FakeIdentityProvider.AUDIENCE,
            "http://evil.example/realms/x",
            Instant.now().plusSeconds(60));

    assertThat(get("/secure/me", token).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("an expired token is 401")
  void expired() throws Exception {
    var token =
        IDP.sign(
            UUID.randomUUID(),
            "anne",
            FakeIdentityProvider.AUDIENCE,
            issuerOf(),
            Instant.now().minusSeconds(60));

    assertThat(get("/secure/me", token).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("realm roles from realm_access.roles decide access")
  void roles() throws Exception {
    assertThat(get("/secure/admin", IDP.token(UUID.randomUUID(), "anne")).statusCode())
        .isEqualTo(403);
    assertThat(get("/secure/admin", IDP.token(UUID.randomUUID(), "root", "app-admin")).statusCode())
        .isEqualTo(200);
  }

  private static String issuerOf() {
    return java.util.Objects.requireNonNull(
        IDP.properties().get("micronaut.security.token.jwt.claims-validators.issuer"));
  }

  private HttpResponse<String> get(String path, @Nullable String token)
      throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      var request = HttpRequest.newBuilder(server.getURI().resolve(path));
      if (token != null) {
        request.header("Authorization", "Bearer " + token);
      }
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
