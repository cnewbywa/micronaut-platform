package io.github.cnewbywa.platform.test;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Stands in for Keycloak: publishes a JWKS and signs RS256 access tokens shaped like Keycloak's
 * (issuer, audience, {@code preferred_username}, {@code resource_access.platform.roles}). Services
 * validate them exactly as they validate real ones.
 */
public final class FakeIdentityProvider implements AutoCloseable {

  private final RSAKey key;
  private final HttpServer server;
  private final String issuer;
  private final String audience;

  /** Starts the key server on a free local port; tokens are for the given service. */
  public FakeIdentityProvider(String audience) {
    this.audience = audience;
    try {
      key = new RSAKeyGenerator(2048).keyID("test-key").generate();
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      var jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      server.createContext(
          "/jwks",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
          });
      server.start();
      issuer = "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/test";
    } catch (JOSEException | IOException e) {
      throw new IllegalStateException("could not start the fake identity provider", e);
    }
  }

  /** The audience this provider issues tokens for. */
  public String audience() {
    return audience;
  }

  /** Properties that make a service trust this provider. */
  public Map<String, String> properties() {
    return Map.of(
        "micronaut.security.token.jwt.signatures.jwks.keycloak.url",
            "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks",
        "micronaut.security.token.jwt.claims-validators.issuer", issuer,
        "micronaut.security.token.jwt.claims-validators.audience", audience);
  }

  /** A valid access token for a user. */
  public String token(UUID subject, String username, String... roles) {
    return sign(subject, username, audience, issuer, Instant.now().plusSeconds(300), roles);
  }

  /** A token with chosen audience, issuer and expiry, for negative tests. */
  public String sign(
      UUID subject,
      String username,
      String audience,
      String tokenIssuer,
      Instant expires,
      String... roles) {
    return build(subject.toString(), username, audience, tokenIssuer, expires, roles);
  }

  /** A valid token whose subject is any text, or whose username is missing. */
  public String malformed(String subject, @Nullable String username) {
    return build(subject, username, audience, issuer, Instant.now().plusSeconds(300));
  }

  private String build(
      String subject,
      @Nullable String username,
      String audience,
      String tokenIssuer,
      Instant expires,
      String... roles) {
    var builder =
        new JWTClaimsSet.Builder()
            .subject(subject)
            .issuer(tokenIssuer)
            // Like the BFF's exchanged tokens: the service, and the app that brings the roles.
            .audience(List.of(audience, "platform"))
            .issueTime(new Date())
            .expirationTime(Date.from(expires))
            .claim("resource_access", Map.of("platform", Map.of("roles", List.of(roles))));
    if (username != null) {
      builder.claim("preferred_username", username);
    }
    var claims = builder.build();
    try {
      var jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
