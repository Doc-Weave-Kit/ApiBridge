package io.github.docweavekit.apibridge.archive;

import java.nio.file.Path;
import java.util.*;

/** Final paths and historical descriptors in deterministic traversal order. */
public final class ExtractResult {
  public enum Status {
    COMPLETE,
    INCOMPLETE,
    COMPLETE_WITH_WARNINGS
  }

  private final List<Path> files, retained, replaced, recovery;
  private final List<String> archives, deleted, skipped, warnings;
  private final Map<Path, String> renamed;
  private final long total, output, peak, elapsed, downloaded, working;
  private final Path root;
  private final Status status;

  static <T> List<T> freeze(Collection<T> items) {
    return Collections.unmodifiableList(new ArrayList<>(items));
  }

  ExtractResult(Operation op) {
    files = freeze(op.files);
    retained = freeze(op.retained);
    replaced = freeze(op.replaced);
    recovery = freeze(op.recovery);
    archives = freeze(op.archives);
    deleted = freeze(op.deleted);
    skipped = freeze(op.skipped);
    warnings = freeze(op.warnings);
    renamed = Collections.unmodifiableMap(new LinkedHashMap<>(op.renamed));
    root = op.x.root;
    total = op.decoded;
    output = op.output;
    peak = op.peak;
    working = op.working;
    downloaded = op.downloaded;
    elapsed = (System.nanoTime() - op.start) / 1000000;
    status =
        op.incomplete
            ? Status.INCOMPLETE
            : warnings.isEmpty() ? Status.COMPLETE : Status.COMPLETE_WITH_WARNINGS;
  }

  public Status getStatus() {
    return status;
  }

  public Path getRoot() {
    return root;
  }

  public List<Path> getFiles() {
    return files;
  }

  public List<Path> getRetainedArchives() {
    return retained;
  }

  public List<Path> getReplacedFiles() {
    return replaced;
  }

  public List<Path> getRecoveryPaths() {
    return recovery;
  }

  public List<String> getExtractedArchives() {
    return archives;
  }

  public List<String> getDeletedSources() {
    return deleted;
  }

  public List<String> getSkippedFiles() {
    return skipped;
  }

  public List<String> getWarnings() {
    return warnings;
  }

  public Map<Path, String> getRenamedFiles() {
    return renamed;
  }

  public long getTotalBytes() {
    return total;
  }

  public long getOutputBytes() {
    return output;
  }

  public long getPeakWorkingBytes() {
    return peak;
  }

  public long getWorkingBytes() {
    return working;
  }

  public long getElapsedMillis() {
    return elapsed;
  }

  /** -1 for local operations. */
  public long getDownloadBytes() {
    return downloaded;
  }
}
