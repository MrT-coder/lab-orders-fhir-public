package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.shl.ShlAccess;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileShlAccessLogRotationTest {

  @TempDir
  Path dir;

  @Test
  void logIsCappedByRotatingAndDroppingTheOldestFile() throws Exception {
    Path file = dir.resolve("access.log");
    FileShlAccessLog log = new FileShlAccessLog(file, 300, 2);

    IntStream.range(0, 40).forEach(i ->
        log.record(new ShlAccess(Instant.parse("2026-12-06T12:00:00Z"), "id-" + i, "Lab", 200)));

    assertThat(file).exists();
    assertThat(dir.resolve("access.log.1")).exists();
    assertThat(dir.resolve("access.log.2")).exists();
    assertThat(dir.resolve("access.log.3")).doesNotExist();
    for (Path p : new Path[] {file, dir.resolve("access.log.1"), dir.resolve("access.log.2")}) {
      assertThat(Files.size(p)).as(p.toString()).isLessThanOrEqualTo(300);
    }
    // Oldest first across rotated files; the newest record is kept, the oldest were dropped.
    assertThat(log.all()).extracting(ShlAccess::id).endsWith("id-39").doesNotContain("id-0");
    assertThat(log.all()).extracting(ShlAccess::id).isSortedAccordingTo(
        (a, b) -> Integer.compare(Integer.parseInt(a.substring(3)), Integer.parseInt(b.substring(3))));
  }

  @Test
  void aLineLargerThanTheCapDoesNotRotateAnEmptyFile() throws Exception {
    // Verifier note (L7): an empty access.log must not be rotated, pushing real rotated files out.
    Path file = dir.resolve("access.log");
    FileShlAccessLog log = new FileShlAccessLog(file, 256, 1);
    String big = "x".repeat(200);

    log.record(new ShlAccess(Instant.parse("2026-12-06T12:00:00Z"), big, big, 200));
    log.record(new ShlAccess(Instant.parse("2026-12-06T12:00:00Z"), big, big, 200));
    Files.writeString(file, "");
    log.record(new ShlAccess(Instant.parse("2026-12-06T12:00:01Z"), big, big, 200));

    assertThat(Files.size(dir.resolve("access.log.1"))).isPositive();
  }
}
