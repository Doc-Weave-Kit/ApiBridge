package io.github.docweavekit.apibridge.archive;

import java.nio.file.Path;
import java.util.Objects;

/** Entry point for local extraction. No client or HTTP adapter required. */
public final class Archives {
  private final Path source;

  private Archives(Path path) {
    source = Objects.requireNonNull(path);
  }

  public static Archives open(Path path) {
    return new Archives(path);
  }

  public Extraction extractTo(Path output) {
    return new Extraction(source, output);
  }
}
