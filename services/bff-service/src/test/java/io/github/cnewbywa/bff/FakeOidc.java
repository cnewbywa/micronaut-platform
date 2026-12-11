package io.github.cnewbywa.bff;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Just enough of an OpenID provider: discovery, authorization with PKCE, and the token grants. */
final class FakeOidc implements AutoCloseable {

  final List<Map<String, String>> grants = new CopyOnWriteArrayList<>();
  final List<Map<String, String>> ended = new CopyOnWriteArrayList<>();
  volatile int endStatus = 204;
  volatile boolean withoutRefreshToken;
  volatile boolean withoutEndSession; // set before the first discovery: the BFF remembers it
  volatile boolean down; // discovery answers 503, as a provider that is still starting
  volatile String endError = "";
  volatile int lifetimeSeconds = 300;
  volatile int refreshStatus = 200;
  volatile int exchangeStatus = 200;
  volatile long refreshDelayMillis;
  volatile String refusedSubjectToken = "";

  private final RSAKey key;
  private final HttpServer server;
  private final String issuer;
  private volatile String nonce = "";
  private volatile String challenge = "";

  FakeOidc() {
    try {
      key = new RSAKeyGenerator(2048).keyID("oidc-key").generate();
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (JOSEException | IOException e) {
      throw new IllegalStateException(e);
    }
    issuer = "http://127.0.0.1:" + server.getAddress().getPort();
    server.createContext(
        "/.well-known/openid-configuration",
        x -> json(x, down ? 503 : 200, down ? "{}" : discovery()));
    server.createContext("/jwks", x -> json(x, 200, new JWKSet(key.toPublicJWK()).toString()));
    server.createContext("/authorize", this::authorize);
    server.createContext("/token", this::token);
    server.createContext("/end-session", this::endSession);
    server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
    server.start();
  }

  String issuer() {
    return issuer;
  }

  private String discovery() {
    var end = withoutEndSession ? "" : "\"end_session_endpoint\":\"" + issuer + "/end-session\",";
    return """
    {"issuer":"%1$s","authorization_endpoint":"%1$s/authorize","token_endpoint":"%1$s/token",\
    %2$s\
    "jwks_uri":"%1$s/jwks","response_types_supported":["code"],\
    "subject_types_supported":["public"],"code_challenge_methods_supported":["S256"],\
    "id_token_signing_alg_values_supported":["RS256"]}\
    """
        .formatted(issuer, end);
  }

  private void authorize(HttpExchange exchange) throws IOException {
    var query = form(exchange.getRequestURI().getRawQuery());
    nonce = query.getOrDefault("nonce", "");
    challenge = query.getOrDefault("code_challenge", "");
    var location =
        query.get("redirect_uri")
            + "?code=the-code&state="
            + URLEncoder.encode(query.getOrDefault("state", ""), StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Location", location);
    exchange.sendResponseHeaders(302, -1);
    exchange.close();
  }

  private void endSession(HttpExchange exchange) throws IOException {
    ended.add(form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    if (endStatus == 204) {
      exchange.sendResponseHeaders(204, -1);
      exchange.close();
    } else {
      json(exchange, endStatus, "{\"error\":\"" + endError + "\"}");
    }
  }

  private void token(HttpExchange exchange) throws IOException {
    var grant = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    grants.add(grant);
    var type = grant.getOrDefault("grant_type", "");
    if ("authorization_code".equals(type)) {
      if (!s256(grant.getOrDefault("code_verifier", "")).equals(challenge)) {
        json(exchange, 400, "{\"error\":\"invalid_grant\"}");
        return;
      }
      json(
          exchange,
          200,
          """
          {"access_token":"access-1",%s"token_type":"Bearer",\
          "expires_in":%d,"id_token":"%s"}\
          """
              .formatted(
                  withoutRefreshToken ? "" : "\"refresh_token\":\"refresh-1\",",
                  lifetimeSeconds,
                  idToken()));
    } else if ("refresh_token".equals(type)) {
      pause(refreshDelayMillis);
      if (refreshStatus != 200) {
        json(exchange, refreshStatus, "{\"error\":\"invalid_grant\"}");
        return;
      }
      json(
          exchange,
          200,
          "{\"access_token\":\"access-2\",\"refresh_token\":\"refresh-2\",\"expires_in\":300}");
    } else {
      var kind = "urn:ietf:params:oauth:token-type:access_token";
      if (!"urn:ietf:params:oauth:grant-type:token-exchange".equals(grant.get("grant_type"))
          || !"platform-bff".equals(grant.get("client_id"))
          || !"test-secret".equals(grant.get("client_secret"))
          || !kind.equals(grant.get("subject_token_type"))
          || !kind.equals(grant.get("requested_token_type"))
          || !grant.containsKey("audience")
          // the app's audience comes second, and brings the roles
          || !"platform".equals(grant.get("audience.further"))) { // exactly: the service, the app
        json(exchange, 400, "{\"error\":\"invalid_request\"}");
        return;
      }
      if (refusedSubjectToken.equals(grant.get("subject_token"))) {
        json(exchange, 400, "{\"error\":\"invalid_request\"}");
        return;
      }
      if (exchangeStatus != 200) {
        json(exchange, exchangeStatus, "{\"error\":\"access_denied\"}");
        return;
      }
      json(
          exchange,
          200,
          "{\"access_token\":\"for-%s-from-%s\",\"expires_in\":300}"
              .formatted(grant.get("audience"), grant.get("subject_token")));
    }
  }

  private static void pause(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  List<String> grantTypes() {
    var types = new ArrayList<String>();
    grants.forEach(g -> types.add(g.getOrDefault("grant_type", "")));
    return types;
  }

  private String idToken() {
    var claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .subject("11111111-1111-7111-8111-111111111111")
            .audience("platform-bff")
            .issueTime(new Date())
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .claim("nonce", nonce)
            .claim("preferred_username", "anne")
            .build();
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

  private static String s256(String verifier) {
    try {
      var hash =
          MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, String> form(String encoded) {
    var values = new HashMap<String, String>();
    for (var pair : encoded.split("&")) {
      var parts = pair.split("=", 2);
      if (parts.length == 2) {
        var key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
        var value = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
        // A key given twice (audience): the first is the key's value, the rest are "<key>.further".
        if (values.containsKey(key)) {
          values.merge(key + ".further", value, (a, b) -> a + "," + b);
        } else {
          values.put(key, value);
        }
      }
    }
    return values;
  }

  private static void json(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
