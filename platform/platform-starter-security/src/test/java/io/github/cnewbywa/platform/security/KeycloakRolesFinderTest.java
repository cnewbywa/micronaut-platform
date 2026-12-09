package io.github.cnewbywa.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KeycloakRolesFinderTest {

  private final KeycloakRolesFinder finder = new KeycloakRolesFinder("platform");

  private static Map<String, Object> access(String app, Object roles) {
    return Map.of("resource_access", Map.of(app, Map.of("roles", roles)));
  }

  @Test
  @DisplayName("roles come from resource_access.<app>.roles")
  void appRoles() {
    assertThat(finder.resolveRoles(access("platform", List.of("app-admin", "x"))))
        .containsExactly("app-admin", "x");
  }

  @Test
  @DisplayName("roles in another app, and realm roles, mean nothing here")
  void otherAppsRoles() {
    assertThat(finder.resolveRoles(access("other-app", List.of("app-admin")))).isEmpty();
    assertThat(finder.resolveRoles(Map.of("realm_access", Map.of("roles", List.of("app-admin")))))
        .isEmpty();
  }

  @Test
  @DisplayName("the app is a setting")
  void configuredApp() {
    var other = new KeycloakRolesFinder("other-app");

    assertThat(other.resolveRoles(access("other-app", List.of("a")))).containsExactly("a");
    assertThat(other.resolveRoles(access("platform", List.of("a")))).isEmpty();
  }

  @Test
  @DisplayName("a plain roles claim is the fallback")
  void plainRoles() {
    assertThat(finder.resolveRoles(Map.of("roles", List.of("a")))).containsExactly("a");
  }

  @Test
  @DisplayName(
      "the plain roles claim also applies when the app has no entry (as designed: Keycloak sends none)")
  void fallbackWithOtherApps() {
    var claims =
        Map.<String, Object>of(
            "resource_access", Map.of("other-app", Map.of("roles", List.of("x"))),
            "roles", List.of("app-admin"));

    assertThat(finder.resolveRoles(claims)).containsExactly("app-admin");
  }

  @Test
  @DisplayName("odd shapes of resource_access give no roles, never a failure")
  void oddShapes() {
    // resource_access without the app, or without roles, falls back to the plain claim: absent
    assertThat(finder.resolveRoles(Map.of("resource_access", Map.of("platform", Map.of()))))
        .isEmpty();
    // resource_access that is not a map, or an app entry that is not
    assertThat(finder.resolveRoles(Map.of("resource_access", "app-admin"))).isEmpty();
    assertThat(finder.resolveRoles(Map.of("resource_access", Map.of("platform", "app-admin"))))
        .isEmpty();
    // roles that is not a list, in either place
    assertThat(finder.resolveRoles(access("platform", "app-admin"))).isEmpty();
    assertThat(finder.resolveRoles(Map.of("roles", "app-admin"))).isEmpty();
  }

  @Test
  @DisplayName("no roles means an empty list, and non-string entries are ignored")
  void noRoles() {
    assertThat(finder.resolveRoles(Map.of())).isEmpty();
    assertThat(finder.resolveRoles(Map.of("roles", List.of(1, "b")))).containsExactly("b");
  }
}
