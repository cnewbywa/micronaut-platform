package io.github.cnewbywa.account.profile;

/** Another person already has the handle. */
class HandleTakenException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final String detail;

  HandleTakenException(String handle) {
    super("The handle " + handle + " is already taken.");
    detail = "The handle " + handle + " is already taken.";
  }

  String detail() {
    return detail;
  }
}
