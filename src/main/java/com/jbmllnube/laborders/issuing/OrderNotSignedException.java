package com.jbmllnube.laborders.issuing;

/** The order has no link or QR yet because it is not signed. */
public class OrderNotSignedException extends RuntimeException {

  public OrderNotSignedException() {
    super("The order is not signed yet");
  }
}
