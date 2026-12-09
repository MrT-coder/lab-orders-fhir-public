package com.jbmllnube.laborders.mapping;

import java.util.Objects;

/** One test on the clinic's menu. {@code mapping} is null when the clinic has no LOINC mapping for it. */
public record CatalogTest(LocalTestCode local, String name, LoincMapping mapping) {

  public CatalogTest {
    Objects.requireNonNull(local, "local");
    Objects.requireNonNull(name, "name");
  }

  /** Only a test with a reviewed mapping can be put in an order. */
  public boolean orderable() {
    return mapping != null && mapping.isReviewed();
  }
}
