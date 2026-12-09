package com.jbmllnube.laborders.emr;

import java.util.List;
import java.util.stream.Collectors;

/** Some tests of an EMR order cannot be matched to an orderable catalog test, so the order cannot be imported. */
public class UnmatchedEmrTestsException extends RuntimeException {

  /** {@code reason} is {@code no-loinc} (the EMR sent no LOINC coding) or {@code not-orderable} (not on our menu). */
  public record Unmatched(String display, String loincCode, String reason) {}

  private final transient List<Unmatched> unmatched;

  public UnmatchedEmrTestsException(List<Unmatched> unmatched) {
    super("Order cannot be imported. Tests without a matching orderable catalog test: "
        + unmatched.stream().map(u -> u.display() + (u.loincCode() == null ? " (no LOINC)" : " (LOINC " + u.loincCode() + ")"))
            .collect(Collectors.joining(", ")));
    this.unmatched = List.copyOf(unmatched);
  }

  public List<Unmatched> unmatched() {
    return unmatched;
  }
}
