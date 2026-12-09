package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.shl.ShlAccess;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Append-only access log, one tab-separated line per access. Recipient and id come from the request,
 * so control characters and Unicode line separators are replaced and length is capped before writing:
 * a client cannot forge lines.
 *
 * <p>Size-capped (S6): when a line would push {@code access.log} past {@code maxBytes}, it is rotated to
 * {@code access.log.1}, older files shift up, and the file beyond {@code keep} is dropped. Disk use stays
 * under {@code maxBytes * (keep + 1)}; a flood of requests can push old entries out, never fill the disk.
 */
public final class FileShlAccessLog implements ShlAccessLog {

  private static final int MAX_FIELD = 200;
  private final Path file;
  private final long maxBytes;
  private final int keep;

  public FileShlAccessLog(Path file, long maxBytes, int keep) {
    if (maxBytes < 256) {
      throw new IllegalArgumentException("Access log max size too small");
    }
    if (keep < 0) {
      throw new IllegalArgumentException("Access log kept files must not be negative");
    }
    this.file = file;
    this.maxBytes = maxBytes;
    this.keep = keep;
  }

  @Override
  public synchronized void record(ShlAccess access) {
    byte[] line = (String.join("\t", access.at().toString(), clean(access.id()), clean(access.recipient()),
        Integer.toString(access.status())) + "\n").getBytes(StandardCharsets.UTF_8);
    try {
      Files.createDirectories(file.getParent());
      if (Files.exists(file) && Files.size(file) > 0 && Files.size(file) + line.length > maxBytes) {
        rotate();
      }
      Files.write(file, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot write the SHL access log", e);
    }
  }

  /** All entries still kept, oldest first. A line that cannot be read is skipped, not fatal. */
  @Override
  public synchronized List<ShlAccess> all() {
    List<ShlAccess> entries = new ArrayList<>();
    for (int i = keep; i >= 0; i--) {
      Path p = i == 0 ? file : rotated(i);
      if (!Files.exists(p)) {
        continue;
      }
      try {
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
          parse(line).ifPresent(entries::add);
        }
      } catch (IOException e) {
        throw new UncheckedIOException("Cannot read the SHL access log", e);
      }
    }
    return entries;
  }

  private void rotate() throws IOException {
    if (keep == 0) {
      Files.delete(file);
      return;
    }
    Files.deleteIfExists(rotated(keep));
    for (int i = keep - 1; i >= 1; i--) {
      if (Files.exists(rotated(i))) {
        Files.move(rotated(i), rotated(i + 1), StandardCopyOption.ATOMIC_MOVE);
      }
    }
    Files.move(file, rotated(1), StandardCopyOption.ATOMIC_MOVE);
  }

  private Path rotated(int index) {
    return file.resolveSibling(file.getFileName() + "." + index);
  }

  private static Optional<ShlAccess> parse(String line) {
    String[] f = line.split("\t", -1);
    try {
      return Optional.of(new ShlAccess(Instant.parse(f[0]), f[1], f[2], Integer.parseInt(f[3])));
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  static String clean(String value) {
    if (value == null) {
      return "";
    }
    String cleaned = value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ").strip();
    return cleaned.length() > MAX_FIELD ? cleaned.substring(0, MAX_FIELD) : cleaned;
  }
}
