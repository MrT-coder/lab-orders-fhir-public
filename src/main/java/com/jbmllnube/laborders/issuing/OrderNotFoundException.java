package com.jbmllnube.laborders.issuing;

/** No such order for this doctor (an order of another doctor looks the same). */
public class OrderNotFoundException extends RuntimeException {

  public OrderNotFoundException() {
    super("Order not found");
  }
}
