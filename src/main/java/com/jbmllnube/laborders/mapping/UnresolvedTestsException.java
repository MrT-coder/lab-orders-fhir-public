package com.jbmllnube.laborders.mapping;

import java.util.List;
import java.util.stream.Collectors;

/** An order cannot be issued: some tests have no LOINC mapping, or only an unreviewed one. */
public final class UnresolvedTestsException extends RuntimeException {

  private final List<LocalTestCode> unmapped;
  private final List<LocalTestCode> unreviewed;

  public UnresolvedTestsException(List<LocalTestCode> unmapped, List<LocalTestCode> unreviewed) {
    super(message(unmapped, unreviewed));
    this.unmapped = List.copyOf(unmapped);
    this.unreviewed = List.copyOf(unreviewed);
  }

  public List<LocalTestCode> unmapped() {
    return unmapped;
  }

  public List<LocalTestCode> unreviewed() {
    return unreviewed;
  }

  private static String message(List<LocalTestCode> unmapped, List<LocalTestCode> unreviewed) {
    return "Order cannot be issued. No LOINC mapping: " + join(unmapped)
        + ". Mapping not reviewed: " + join(unreviewed) + ".";
  }

  private static String join(List<LocalTestCode> codes) {
    return codes.isEmpty() ? "none" : codes.stream().map(LocalTestCode::toString).collect(Collectors.joining(", "));
  }
}
