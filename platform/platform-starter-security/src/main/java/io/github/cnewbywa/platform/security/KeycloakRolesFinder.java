package io.github.cnewbywa.platform.security;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Value;
import io.micronaut.security.token.DefaultRolesFinder;
import io.micronaut.security.token.RolesFinder;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;

/**
 * Reads the person's roles in this app from Keycloak's {@code resource_access.<app>.roles} claim,
 * the way Keycloak puts the client roles of an audience in access tokens, and falls back to a plain
 * {@code roles} claim. Roles in other apps (other entries of {@code resource_access}) and realm
 * roles mean nothing here, so that an admin of one app has no rights in another.
 *
 * <p>The app is the client id of its resource client, {@code platform.security.app}.
 */
@Singleton
@Replaces(DefaultRolesFinder.class)
final class KeycloakRolesFinder implements RolesFinder {

  private final String app;

  KeycloakRolesFinder(@Value("${platform.security.app:platform}") String app) {
    this.app = app;
  }

  @Override
  public List<String> resolveRoles(Map<String, Object> claims) {
    if (claims.get("resource_access") instanceof Map<?, ?> resources
        && resources.get(app) instanceof Map<?, ?> access
        && access.get("roles") instanceof List<?> roles) {
      return strings(roles);
    }
    return claims.get("roles") instanceof List<?> roles ? strings(roles) : List.of();
  }

  private static List<String> strings(List<?> values) {
    return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
  }
}
