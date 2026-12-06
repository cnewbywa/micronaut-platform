package io.github.cnewbywa.account.profile;

/** A profile change that is well-formed but not acceptable. */
class InvalidProfileException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final String detail;

  InvalidProfileException(String message) {
    super(message);
    detail = message;
  }

  String detail() {
    return detail;
  }
}
