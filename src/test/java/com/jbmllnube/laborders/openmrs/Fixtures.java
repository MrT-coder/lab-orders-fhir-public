package com.jbmllnube.laborders.openmrs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Reads the responses captured from a live OpenMRS under {@code src/test/resources/openmrs}. */
final class Fixtures {

  private Fixtures() {}

  static String read(String name) throws IOException {
    try (InputStream in = Fixtures.class.getResourceAsStream("/openmrs/" + name)) {
      if (in == null) {
        throw new IOException("Missing fixture " + name);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
