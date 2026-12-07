package io.github.cnewbywa.bff.auth;

import java.util.concurrent.CompletionStage;

/**
 * The sessions somebody has logged out of. Deleting a session is not enough: a request that is
 * still running saves its own copy when it ends, which brings the session back.
 */
interface EndedSessions {

  /** Records that the session may never be used again. */
  CompletionStage<Void> end(String sessionId);

  /** Whether it was ended. Asking keeps the record for as long as the session is being tried. */
  CompletionStage<Boolean> isEnded(String sessionId);
}
