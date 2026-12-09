package com.jbmllnube.laborders.mapping;

import java.util.Objects;

/** A mapping from one local test code to one LOINC code, with its review status. */
public record LoincMapping(LocalTestCode local, String loincCode, String loincDisplay, ReviewStatus status) {

  public static final String LOINC_SYSTEM = "http://loinc.org";

  public LoincMapping {
    Objects.requireNonNull(local, "local");
    Objects.requireNonNull(loincCode, "loincCode");
    Objects.requireNonNull(loincDisplay, "loincDisplay");
    Objects.requireNonNull(status, "status");
  }

  public boolean isReviewed() {
    return status == ReviewStatus.REVIEWED;
  }
}
