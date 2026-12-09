package com.jbmllnube.laborders.issuing;

/** An order waits for the doctor's signature, then is signed and has its SMART Health Link. */
public enum OrderStatus {
  PENDING_SIGNATURE,
  SIGNED
}
