package io.github.docweavekit.apibridge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/** Deferred operation on a caller-confined request. */
public final class Download {
  private final Request request;
  private final Path path;

  Download(Request request, Path path) {
    this.request = request;
    this.path = path;
  }

  public Download to(Path target) {
    return new Download(request, Objects.requireNonNull(target));
  }

  private Path target() {
    return Objects.requireNonNull(path, "Call to(Path) first");
  }

  public long execute() throws IOException {
    return request.downloadTo(target());
  }
}
