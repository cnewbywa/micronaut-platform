package io.github.cnewbywa.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KeycloakRolesFinderTest {

  private final KeycloakRolesFinder finder = new KeycloakRolesFinder();

  @Test
  @DisplayName("realm roles come from realm_access.roles")
  void realmAccessRoles() {
    var claims = Map.<String, Object>of("realm_access", Map.of("roles", List.of("app-admin", "x")));

    assertThat(finder.resolveRoles(claims)).containsExactly("app-admin", "x");
  }

  @Test
  @DisplayName("a plain roles claim is the fallback")
  void plainRoles() {
    assertThat(finder.resolveRoles(Map.of("roles", List.of("a")))).containsExactly("a");
  }

  @Test
  @DisplayName("no roles means an empty list, and non-string entries are ignored")
  void noRoles() {
    assertThat(finder.resolveRoles(Map.of())).isEmpty();
    assertThat(finder.resolveRoles(Map.of("roles", List.of(1, "b")))).containsExactly("b");
  }
}
