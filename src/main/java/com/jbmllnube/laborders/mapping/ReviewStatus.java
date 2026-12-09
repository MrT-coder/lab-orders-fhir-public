package com.jbmllnube.laborders.mapping;

/** Whether a person has confirmed a local-to-LOINC mapping. Only reviewed mappings may be used in an order. */
public enum ReviewStatus {
  PROPOSED,
  REVIEWED
}
