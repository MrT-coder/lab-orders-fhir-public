package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemShlFileStoreTest {

  @TempDir
  Path dir;

  @Test
  void storesAndReadsBackByValidId() {
    FileSystemShlFileStore store = new FileSystemShlFileStore(dir);
    String id = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJ0123-_6";

    store.put(id, "header..iv.cipher.tag");

    assertThat(store.get(id)).contains("header..iv.cipher.tag");
    assertThat(store.get("b".repeat(43))).isEmpty();
  }

  @Test
  void invalidIdsAreNeverResolvedToPaths() {
    FileSystemShlFileStore store = new FileSystemShlFileStore(dir);

    assertThat(store.get("../../etc/passwd")).isEmpty();
    assertThatThrownBy(() -> store.put("../x", "jwe")).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Invalid SHL id");
  }

  @Test
  void writesLeaveOnlyTheFinalFile() throws Exception {
    // S6: files are written to a temp file and moved atomically; nothing else may remain.
    FileSystemShlFileStore store = new FileSystemShlFileStore(dir);
    String id = "c".repeat(43);

    store.put(id, "header..iv.cipher.tag");

    try (Stream<Path> files = Files.list(dir)) {
      assertThat(files.map(p -> p.getFileName().toString())).containsExactly(id + ".jwe");
    }
    assertThat(store.get(id)).contains("header..iv.cipher.tag");
  }
}
