package io.github.cnewbywa.bff;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cnewbywa.platform.test.SharedValkey;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Its own application: what the provider offers is read once and remembered. */
class LogoutWithoutEndSessionTest {

  @Test
  @DisplayName("with a provider that cannot end sessions, logout fails and says so")
  void notSignedOut() throws Exception {
    try (var oidc = new FakeOidc()) {
      oidc.withoutEndSession = true;
      Map<String, Object> properties =
          Map.of(
              "micronaut.security.oauth2.clients.keycloak.openid.issuer",
              oidc.issuer(),
              "micronaut.security.oauth2.clients.keycloak.client-secret",
              "test-secret",
              "micronaut.session.http.cookie-secure",
              "false",
              "redis.uri",
              SharedValkey.uri());
      try (var server = ApplicationContext.run(EmbeddedServer.class, properties);
          var browser = new Browser("http://localhost:" + server.getPort())) {
        browser.signIn();

        var out =
            browser.send(
                "POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");

        assertThat(out.statusCode()).isEqualTo(503);
        assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);

        // With no token to end it with, there is no sign-out page to send the browser to either.
        try (var stranger = new Browser("http://localhost:" + server.getPort())) {
          var nowhere =
              stranger.send(
                  "POST", "/logout", "{}", "X-CSRF", "1", "Content-Type", "application/json");
          assertThat(nowhere.statusCode()).isEqualTo(503);
        }
      }
    }
  }
}
