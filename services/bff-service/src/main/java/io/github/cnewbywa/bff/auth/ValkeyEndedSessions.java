package io.github.cnewbywa.bff.auth;

import io.lettuce.core.GetExArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.micronaut.session.http.HttpSessionConfiguration;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/** Kept in Valkey, so a logout counts on every instance. */
@Singleton
class ValkeyEndedSessions implements EndedSessions {

  private static final String PREFIX = "bff:ended-session:";
  // Longer than any request can run, so its late save can not outlive the record.
  private static final Duration MARGIN = Duration.ofMinutes(5);
  private static final long STORE_SECONDS = 5;

  private final StatefulRedisConnection<String, String> valkey;
  private final Duration keep;

  ValkeyEndedSessions(
      StatefulRedisConnection<String, String> valkey, HttpSessionConfiguration sessions) {
    this.valkey = valkey;
    this.keep = sessions.getMaxInactiveInterval().plus(MARGIN);
  }

  @Override
  public CompletionStage<Void> end(String sessionId) {
    return valkey
        .async()
        .setex(PREFIX + sessionId, keep.toSeconds(), "1")
        .toCompletableFuture()
        .orTimeout(STORE_SECONDS, TimeUnit.SECONDS)
        .thenApply(ok -> null);
  }

  @Override
  public CompletionStage<Boolean> isEnded(String sessionId) {
    return valkey
        .async()
        .getex(PREFIX + sessionId, GetExArgs.Builder.ex(keep))
        .toCompletableFuture()
        .orTimeout(STORE_SECONDS, TimeUnit.SECONDS)
        .thenApply(value -> value != null);
  }
}
