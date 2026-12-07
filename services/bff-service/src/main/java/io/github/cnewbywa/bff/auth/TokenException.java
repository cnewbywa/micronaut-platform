package io.github.cnewbywa.bff.auth;

/** No usable token could be obtained; the person has to sign in again or try later. */
public class TokenException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  TokenException(String message) {
    super(message);
  }

  TokenException(String message, Throwable cause) {
    super(message, cause);
  }
}
