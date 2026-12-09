package com.jbmllnube.laborders.emr;

import java.util.UUID;

/** The same EMR order was already imported by this doctor. */
public class EmrOrderAlreadyImportedException extends RuntimeException {

  private final transient UUID orderId;

  public EmrOrderAlreadyImportedException(UUID orderId) {
    super("This OpenMRS order was already imported");
    this.orderId = orderId;
  }

  /** The order created by the first import; null when it could not be looked up. */
  public UUID orderId() {
    return orderId;
  }
}
