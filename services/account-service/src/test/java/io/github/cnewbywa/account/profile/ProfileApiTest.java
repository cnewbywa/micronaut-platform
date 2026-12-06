package io.github.cnewbywa.account.profile;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cnewbywa.platform.test.FakeIdentityProvider;
import io.github.cnewbywa.platform.test.SharedPostgres;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@MicronautTest(transactional = false)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfileApiTest implements TestPropertyProvider {

  private final FakeIdentityProvider identity = new FakeIdentityProvider("account-service");
  private final HttpClient http = HttpClient.newHttpClient();
  private Map<String, String> database = Map.of();

  @Inject EmbeddedServer server;
  @Inject ObjectMapper json;

  @Override
  public Map<String, String> getProperties() {
    database = SharedPostgres.newDatabase("account_test");
    var all = new HashMap<>(database);
    all.putAll(identity.properties());
    return all;
  }

  @AfterAll
  void stop() {
    http.close();
    identity.close();
  }

  private HttpResponse<String> send(
      String method, String path, @Nullable String token, @Nullable Object body)
      throws IOException, InterruptedException {
    return sendRaw(method, path, token, body == null ? null : json.writeValueAsString(body));
  }

  private HttpResponse<String> sendRaw(
      String method, String path, @Nullable String token, @Nullable String text)
      throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + path))
            .header("Content-Type", "application/json")
            .method(method, text == null ? BodyPublishers.noBody() : BodyPublishers.ofString(text));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return http.send(request.build(), BodyHandlers.ofString());
  }

  private ProfileResponse profile(HttpResponse<String> response) throws IOException {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return Objects.requireNonNull(json.readValue(response.body(), ProfileResponse.class));
  }

  private int outboxEvents(UUID aggregate, String type) throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                database.get("datasources.default.url"),
                database.get("datasources.default.username"),
                database.get("datasources.default.password"));
        var statement =
            connection.prepareStatement(
                "select count(*) from platform_outbox where aggregate_id = ? and event_type = ?")) {
      statement.setObject(1, aggregate);
      statement.setString(2, type);
      try (var rows = statement.executeQuery()) {
        rows.next();
        return rows.getInt(1);
      }
    }
  }

  private String outboxPayloads(UUID aggregate) throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                database.get("datasources.default.url"),
                database.get("datasources.default.username"),
                database.get("datasources.default.password"));
        var statement =
            connection.prepareStatement(
                "select coalesce(string_agg(payload::text, ' '), '') from platform_outbox"
                    + " where aggregate_id = ?")) {
      statement.setObject(1, aggregate);
      try (var rows = statement.executeQuery()) {
        rows.next();
        return rows.getString(1);
      }
    }
  }

  @Test
  @DisplayName("events carry no handle, name or bio")
  void eventsHoldNoPersonalData() throws Exception {
    var token = identity.token(UUID.randomUUID(), "Petra", "user");
    var body = new ProfileUpdate("Petra Example", "About Petra", "en", "UTC", "public");

    var saved = profile(send("PUT", "/api/accounts/me", token, body));

    var payloads = outboxPayloads(saved.id());
    assertThat(payloads).contains(saved.id().toString());
    assertThat(payloads.toLowerCase(java.util.Locale.ROOT))
        .doesNotContain("petra")
        .doesNotContain("example")
        .doesNotContain("about");
  }

  @Test
  @DisplayName("creates the profile on first sign-in, once, and records the event")
  void firstSignIn() throws Exception {
    var token = identity.token(UUID.randomUUID(), "Anne", "user");

    var first = profile(send("GET", "/api/accounts/me", token, null));
    var second = profile(send("GET", "/api/accounts/me", token, null));

    assertThat(first.handle()).isEqualTo("anne");
    assertThat(first.language()).isEqualTo("en");
    assertThat(first.visibility()).isEqualTo("public");
    assertThat(second.id()).isEqualTo(first.id());
    assertThat(outboxEvents(first.id(), "user-registered")).isEqualTo(1);
  }

  @Test
  @DisplayName("changes the profile and records the event")
  void update() throws Exception {
    var token = identity.token(UUID.randomUUID(), "bob", "user");
    var body = new ProfileUpdate("Bob B", "Hello", "fi", "Europe/Helsinki", "private");

    var updated = profile(send("PUT", "/api/accounts/me", token, body));

    assertThat(updated.displayName()).isEqualTo("Bob B");
    assertThat(updated.language()).isEqualTo("fi");
    assertThat(updated.visibility()).isEqualTo("private");
    assertThat(outboxEvents(updated.id(), "user-registered")).isEqualTo(1);
    assertThat(outboxEvents(updated.id(), "profile-updated")).isEqualTo(1);
    assertThat(outboxPayloads(updated.id())).contains("\"visibility\": \"private\"");

    var reread = profile(send("GET", "/api/accounts/me", token, null));
    assertThat(reread.displayName()).isEqualTo("Bob B");
    assertThat(reread.bio()).isEqualTo("Hello");
    assertThat(reread.timeZone()).isEqualTo("Europe/Helsinki");
  }

  @Test
  @DisplayName("four first sign-ins at once make one profile and one event")
  void concurrentFirstSignIn() throws Exception {
    var token = identity.token(UUID.randomUUID(), "gina", "user");
    var ready = new java.util.concurrent.CountDownLatch(4);
    var go = new java.util.concurrent.CountDownLatch(1);
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
      var calls = new java.util.ArrayList<java.util.concurrent.Future<HttpResponse<String>>>();
      for (int i = 0; i < 4; i++) {
        calls.add(
            pool.submit(() -> {
              ready.countDown();
              go.await();
              return send("GET", "/api/accounts/me", token, null);
            }));
      }
      ready.await();
      go.countDown();
      var ids = new java.util.HashSet<UUID>();
      for (var call : calls) {
        var response = call.get();
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        ids.add(profile(response).id());
      }
      assertThat(ids).hasSize(1);
      assertThat(outboxEvents(ids.iterator().next(), "user-registered")).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("rejects invalid input with 400")
  void invalid() throws Exception {
    var token = identity.token(UUID.randomUUID(), "carol", "user");
    var before = profile(send("GET", "/api/accounts/me", token, null));
    var invalid =
        new ProfileUpdate[] {
          new ProfileUpdate("", "", "en", "UTC", "public"),
          new ProfileUpdate("x".repeat(51), "", "en", "UTC", "public"),
          new ProfileUpdate("Carol", "x".repeat(281), "en", "UTC", "public"),
          new ProfileUpdate("Carol", "", "de", "UTC", "public"),
          new ProfileUpdate("Carol", "", "en", "UTC", "friends"),
          new ProfileUpdate("Carol", "", "en", "Mars/Base", "public"),
        };

    for (var body : invalid) {
      assertThat(send("PUT", "/api/accounts/me", token, body).statusCode())
          .as(body.toString())
          .isEqualTo(400);
    }

    assertThat(profile(send("GET", "/api/accounts/me", token, null))).isEqualTo(before);
    assertThat(outboxEvents(before.id(), "profile-updated")).isZero();
  }

  @Test
  @DisplayName("rejects bodies that are incomplete, null, blank, too long or not JSON")
  void malformed() throws Exception {
    var token = identity.token(UUID.randomUUID(), "dora", "user");
    var before = profile(send("GET", "/api/accounts/me", token, null));
    var ok = "\"language\":\"en\",\"timeZone\":\"UTC\",\"visibility\":\"public\"";
    var bodies =
        new String[] {
          "{}",
          "{\"displayName\":\"Dora\"}",
          "{\"displayName\":null," + ok + "}",
          "{\"displayName\":\"   \"," + ok + "}",
          "{\"displayName\":\"Dora\",\"language\":\"en\",\"timeZone\":\""
              + "z".repeat(65)
              + "\",\"visibility\":\"public\"}",
          "{\"displayName\":",
          "not json",
        };

    for (var body : bodies) {
      assertThat(sendRaw("PUT", "/api/accounts/me", token, body).statusCode())
          .as(body)
          .isEqualTo(400);
    }

    assertThat(profile(send("GET", "/api/accounts/me", token, null))).isEqualTo(before);
  }

  @Test
  @DisplayName("strips surrounding whitespace from the display name before storing it")
  void stripsName() throws Exception {
    var token = identity.token(UUID.randomUUID(), "olga", "user");
    var body = new ProfileUpdate("  Olga  ", "", "en", "UTC", "public");

    assertThat(profile(send("PUT", "/api/accounts/me", token, body)).displayName())
        .isEqualTo("Olga");
    assertThat(profile(send("GET", "/api/accounts/me", token, null)).displayName())
        .isEqualTo("Olga");
  }

  @Test
  @DisplayName("accepts the longest name and bio, and a missing bio")
  void limits() throws Exception {
    var token = identity.token(UUID.randomUUID(), "hugo", "user");
    var longest = new ProfileUpdate("x".repeat(50), "y".repeat(280), "sv", "UTC", "public");
    var noBio =
        Map.of("displayName", "Hugo", "language", "en", "timeZone", "UTC", "visibility", "public");

    var saved = profile(send("PUT", "/api/accounts/me", token, longest));
    assertThat(saved.displayName()).hasSize(50);
    assertThat(saved.bio()).hasSize(280);
    assertThat(profile(send("PUT", "/api/accounts/me", token, noBio)).bio()).isNull();
  }

  @Test
  @DisplayName("a handle that someone else has taken gives 409")
  void handleTaken() throws Exception {
    var first = identity.token(UUID.randomUUID(), "erin", "user");
    var second = identity.token(UUID.randomUUID(), "Erin", "user");

    assertThat(send("GET", "/api/accounts/me", first, null).statusCode()).isEqualTo(200);
    assertThat(send("GET", "/api/accounts/me", second, null).statusCode()).isEqualTo(409);
  }

  @Test
  @DisplayName(
      "changing a profile whose handle someone else has taken gives 409 and stores nothing")
  void handleTakenOnUpdate() throws Exception {
    var owner = identity.token(UUID.randomUUID(), "ines", "user");
    var subject = UUID.randomUUID();
    var other = identity.token(subject, "Ines", "user");
    var body = new ProfileUpdate("Ines 2", "", "en", "UTC", "public");

    assertThat(send("GET", "/api/accounts/me", owner, null).statusCode()).isEqualTo(200);
    assertThat(send("PUT", "/api/accounts/me", other, body).statusCode()).isEqualTo(409);

    assertThat(profileRows(subject)).isZero();
  }

  private int profileRows(UUID subject) throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                database.get("datasources.default.url"),
                database.get("datasources.default.username"),
                database.get("datasources.default.password"));
        var statement =
            connection.prepareStatement("select count(*) from account_profile where subject = ?")) {
      statement.setObject(1, subject);
      try (var rows = statement.executeQuery()) {
        rows.next();
        return rows.getInt(1);
      }
    }
  }

  @Test
  @DisplayName("a token without a usable subject or username gives 401")
  void unusableToken() throws Exception {
    var notAUuid = identity.malformed("not-a-uuid", "frank");
    var noUsername = identity.malformed(UUID.randomUUID().toString(), null);

    assertThat(send("GET", "/api/accounts/me", notAUuid, null).statusCode()).isEqualTo(401);
    assertThat(send("GET", "/api/accounts/me", noUsername, null).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("requires a token; health stays open")
  void security() throws Exception {
    assertThat(send("GET", "/api/accounts/me", null, null).statusCode()).isEqualTo(401);
    assertThat(send("GET", "/health", null, null).statusCode()).isEqualTo(200);
  }
}
