package io.github.cnewbywa.bff.auth;

import static org.assertj.core.api.Assertions.assertThat;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.serde.ObjectMapper;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LogoutFilterTest {

  private static EndedSessions endingWith(CompletableFuture<Void> end) {
    return new EndedSessions() {
      @Override
      public CompletionStage<Void> end(String sessionId) {
        return end;
      }

      @Override
      public CompletionStage<Boolean> isEnded(String sessionId) {
        return CompletableFuture.completedFuture(false);
      }
    };
  }

  private static CompletableFuture<MutableHttpResponse<?>> logout(CompletableFuture<Void> end) {
    var request = HttpRequest.POST("/logout", "{}");
    request.setAttribute(LogoutFilter.class.getName() + ".sessionId", "abc");
    // Recording does not call the provider.
    var tokens =
        new TokenClient(
            ObjectMapper.getDefault(), "http://unused.invalid", "platform-bff", "none", "platform");
    return new LogoutFilter(endingWith(end), tokens, r -> "http://unused.invalid")
        .record(request, HttpResponse.ok())
        .toCompletableFuture();
  }

  @Test
  @DisplayName("logout is answered only once it has been recorded")
  void waitsForTheRecord() {
    var end = new CompletableFuture<Void>();
    var response = logout(end);
    assertThat(response).isNotDone();

    end.complete(null);

    assertThat(response.join().code()).isEqualTo(200);
  }

  @Test
  @DisplayName("a logout that can not be recorded is not reported as done")
  void storeFailure() {
    var response = logout(CompletableFuture.failedFuture(new IllegalStateException("store down")));

    assertThat(response.join().code()).isEqualTo(503);
  }
}
