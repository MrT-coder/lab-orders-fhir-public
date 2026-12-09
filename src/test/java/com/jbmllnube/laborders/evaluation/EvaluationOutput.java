package com.jbmllnube.laborders.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes one measurement as JSON under {@code target/evaluation}, or the directory named by the
 * {@code evaluation.out} system property, so a run can be copied into {@code research/evaluation/}.
 */
final class EvaluationOutput {

  private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

  private EvaluationOutput() {}

  static Path write(String name, Object result) {
    Path dir = Path.of(System.getProperty("evaluation.out", "target/evaluation"));
    Path file = dir.resolve(name + ".json");
    try {
      Files.createDirectories(dir);
      JSON.writeValue(file.toFile(), result);
      return file;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
