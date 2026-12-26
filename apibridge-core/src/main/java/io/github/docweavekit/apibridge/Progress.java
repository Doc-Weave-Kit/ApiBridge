package io.github.docweavekit.apibridge;

@FunctionalInterface
public interface Progress {
  /** Total is -1 for unknown lengths. */
  void update(long bytes, long total);
}
