package com.jbmllnube.laborders.mapping;

import java.util.Objects;

/** A test code as the ordering system knows it: its own code system and code. */
public record LocalTestCode(String system, String code) {

  public LocalTestCode {
    Objects.requireNonNull(system, "system");
    Objects.requireNonNull(code, "code");
  }

  @Override
  public String toString() {
    return system + "|" + code;
  }
}
