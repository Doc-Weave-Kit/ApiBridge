package io.github.docweavekit.apibridge;

import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class Body {
  interface Source {
    InputStream open() throws IOException;
  }

  final Source source;
  final long length;
  final boolean repeatable;

  Body(Source source, long length, boolean repeatable) {
    this.source = source;
    this.length = length;
    this.repeatable = repeatable;
  }

  static Body bytes(byte[] bytes) {
    return new Body(() -> new ByteArrayInputStream(bytes), bytes.length, true);
  }

  static Body once(InputStream stream) {
    AtomicBoolean used = new AtomicBoolean();
    return new Body(
        () -> {
          if (!used.compareAndSet(false, true))
            throw new IllegalStateException("Stream already used");
          return stream;
        },
        -1,
        false);
  }
}
