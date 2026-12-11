package io.github.cnewbywa.bff;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cnewbywa.platform.test.SharedValkey;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The identity provider may start after the BFF, or be away while it starts. */
class LateProviderTest {

  @Test
  @DisplayName("sign-in works once the provider is up, without restarting the BFF")
  void recovers() throws Exception {
    try (var oidc = new FakeOidc()) {
      oidc.down = true;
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
        assertThat(browser.send("GET", "/oauth/login/keycloak", null).statusCode())
            .isGreaterThanOrEqualTo(500);

        oidc.down = false;

        browser.signIn();
        assertThat(browser.send("GET", "/api/session", null).statusCode()).isEqualTo(200);
      }
    }
  }
}
