package io.github.cnewbywa.bff.auth;

/** No usable token could be obtained. */
public class TokenException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** What the failure means for the person. */
  public enum Reason {
    /** The session cannot continue: no refresh token, or the provider rejected it. */
    SIGN_IN_AGAIN,
    /** The provider refused something that signing in again would not change. */
    REFUSED,
    /** The provider could not be reached or failed. */
    UNAVAILABLE
  }

  private final Reason reason;

  TokenException(Reason reason, String message) {
    super(message);
    this.reason = reason;
  }

  TokenException(String message, Throwable cause) {
    super(message, cause);
    this.reason = Reason.UNAVAILABLE;
  }

  public Reason reason() {
    return reason;
  }
}
