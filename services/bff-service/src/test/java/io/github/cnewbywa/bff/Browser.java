package io.github.cnewbywa.bff;

import java.io.IOException;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** A tiny browser: keeps the cookies of one site and follows no redirects by itself. */
final class Browser implements AutoCloseable {

  final Map<String, String> cookies = new LinkedHashMap<>();
  private final HttpClient http = HttpClient.newHttpClient();
  private final String base;

  Browser(String base) {
    this.base = base;
  }

  HttpResponse<String> send(String method, String target, @Nullable String body, String... headers)
      throws IOException, InterruptedException {
    var uri = URI.create(target.startsWith("http") ? target : base + target);
    var own = uri.toString().startsWith(base);
    var request =
        HttpRequest.newBuilder(uri)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (headers.length > 0) {
      request.headers(headers);
    }
    if (own && !cookies.isEmpty()) {
      request.header(
          "Cookie",
          cookies.entrySet().stream()
              .map(c -> c.getKey() + "=" + c.getValue())
              .collect(Collectors.joining("; ")));
    }
    var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    if (own) {
      for (var header : response.headers().allValues("Set-Cookie")) {
        for (var cookie : HttpCookie.parse(header)) {
          if (cookie.getValue().isEmpty() || cookie.getMaxAge() == 0) {
            cookies.remove(cookie.getName());
          } else {
            cookies.put(cookie.getName(), cookie.getValue());
          }
        }
      }
    }
    return response;
  }

  /** Signs in through the identity provider, as a browser following the redirects would. */
  void signIn() throws IOException, InterruptedException {
    var toProvider = send("GET", "/oauth/login/keycloak", null);
    var back = send("GET", location(toProvider), null);
    send("GET", location(back), null);
  }

  static String location(HttpResponse<?> response) {
    return response
        .headers()
        .firstValue("Location")
        .orElseThrow(() -> new AssertionError("no redirect: " + response.statusCode()));
  }

  @Override
  public void close() {
    http.close();
  }
}
