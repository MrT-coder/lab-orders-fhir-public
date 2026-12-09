package com.jbmllnube.laborders.account;

/** Wrong email or wrong password: deliberately the same error, so the answer does not reveal which. */
public class InvalidCredentialsException extends RuntimeException {

  public InvalidCredentialsException() {
    super("Invalid email or password");
  }
}
