package io.github.cnewbywa.platform.security;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.security.token.DefaultRolesFinder;
import io.micronaut.security.token.RolesFinder;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;

/**
 * Reads realm roles from Keycloak's {@code realm_access.roles} claim, the way Keycloak puts them in
 * access tokens, and falls back to a plain {@code roles} claim.
 */
@Singleton
@Replaces(DefaultRolesFinder.class)
final class KeycloakRolesFinder implements RolesFinder {

  @Override
  public List<String> resolveRoles(Map<String, Object> claims) {
    if (claims.get("realm_access") instanceof Map<?, ?> realmAccess
        && realmAccess.get("roles") instanceof List<?> roles) {
      return strings(roles);
    }
    return claims.get("roles") instanceof List<?> roles ? strings(roles) : List.of();
  }

  private static List<String> strings(List<?> values) {
    return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
  }
}
