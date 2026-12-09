package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.shl.ShlAccess;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileShlAccessLogTest {

  @TempDir
  Path dir;

  @Test
  void unicodeLineSeparatorsInTheRecipientAreReplaced() throws Exception {
    // Verifier note 2: \p{Cntrl} is ASCII only; U+2028, U+2029 and U+0085 could break lines in a log viewer.
    FileShlAccessLog log = new FileShlAccessLog(dir.resolve("access.log"), 10_000, 1);

    log.record(new ShlAccess(Instant.parse("2026-12-06T12:00:00Z"), "id", "Lab fake entry\u0085x", 200));

    String written = Files.readString(dir.resolve("access.log"), StandardCharsets.UTF_8);
    assertThat(written).doesNotContain(" ", " ", "\u0085");
    assertThat(log.all()).singleElement().satisfies(a -> assertThat(a.recipient()).isEqualTo("Lab fake entry x"));
  }
}
