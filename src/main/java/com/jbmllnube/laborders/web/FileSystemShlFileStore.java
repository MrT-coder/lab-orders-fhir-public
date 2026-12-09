package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.shl.ShlFileStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * Stores each encrypted SHL file as {@code <id>.jwe} in one directory. Ids are validated before any path
 * is built, and each file is written to a temp file and moved into place atomically.
 */
public final class FileSystemShlFileStore implements ShlFileStore {

  private final Path dir;

  public FileSystemShlFileStore(Path dir) {
    this.dir = dir;
    try {
      Files.createDirectories(dir);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot create the SHL store directory", e);
    }
  }

  @Override
  public void put(String id, String jwe) {
    if (!ShlIds.isValid(id)) {
      throw new IllegalArgumentException("Invalid SHL id");
    }
    // Write aside, then move into place: a concurrent GET sees the whole file or none (S6).
    Path tmp = null;
    try {
      tmp = Files.createTempFile(dir, ".", ".tmp");
      Files.writeString(tmp, jwe, StandardCharsets.US_ASCII);
      Files.move(tmp, dir.resolve(id + ".jwe"), StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      deleteQuietly(tmp);
      throw new UncheckedIOException("Cannot store the SHL file", e);
    }
  }

  @Override
  public Optional<String> get(String id) {
    if (!ShlIds.isValid(id)) {
      return Optional.empty();
    }
    Path file = dir.resolve(id + ".jwe");
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      return Optional.of(Files.readString(file, StandardCharsets.US_ASCII));
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot read the SHL file", e);
    }
  }

  private static void deleteQuietly(Path tmp) {
    if (tmp == null) {
      return;
    }
    try {
      Files.deleteIfExists(tmp);
    } catch (IOException ignored) {
      // The temp file name is not a valid id, so a leftover is never served.
    }
  }
}
