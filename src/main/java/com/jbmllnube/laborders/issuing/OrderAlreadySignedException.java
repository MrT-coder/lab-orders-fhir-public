package com.jbmllnube.laborders.issuing;

/** The order is already signed; signing it again would issue a second link for the same order. */
public class OrderAlreadySignedException extends RuntimeException {

  public OrderAlreadySignedException() {
    super("The order is already signed");
  }
}
