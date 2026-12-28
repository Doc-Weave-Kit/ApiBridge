package io.github.docweavekit.apibridge.archive;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** A failure before commit. Paths are for the caller, never logged by the engine. */
public final class ArchiveException extends IOException {
  public enum Kind {
    INVALID,
    UNSUPPORTED,
    CORRUPT,
    UNSAFE,
    CONFLICT,
    LIMIT,
    CANCELLED,
    IO,
    PUBLICATION,
    CALLBACK,
    CLEANUP
  }

  public final Kind kind;
  public final Phase phase;
  public final Path root;
  private final List<Path> recovery = new ArrayList<>();

  public ArchiveException(Kind kind, String reason, Throwable cause) {
    this(kind, reason, null, null, cause);
  }

  public ArchiveException(Kind kind, String reason) {
    this(kind, reason, null, null, null);
  }

  ArchiveException(Kind kind, String reason, Phase phase, Path root, Throwable cause) {
    super(reason, cause);
    this.kind = kind;
    this.phase = phase;
    this.root = root;
  }

  void residue(Path path, Exception reason) {
    recovery.add(path);
    addSuppressed(reason);
  }

  public List<Path> getRecoveryPaths() {
    return Collections.unmodifiableList(recovery);
  }
}
