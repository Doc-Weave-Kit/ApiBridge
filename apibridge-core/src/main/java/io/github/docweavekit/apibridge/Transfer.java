package io.github.docweavekit.apibridge;

import java.io.*;

final class Transfer extends FilterInputStream {
  private final Budget budget;
  private final Progress progress;
  private final long length;
  long count;

  Transfer(InputStream in, Budget budget, Progress progress, long length) {
    super(in);
    this.budget = budget;
    this.progress = progress;
    this.length = length;
  }

  private void advance(int n) {
    budget.remaining();
    if (n > 0) {
      count += n;
      if (progress != null) progress.update(count, length);
    }
  }

  public int read() throws IOException {
    budget.remaining();
    int value = in.read();
    advance(value < 0 ? 0 : 1);
    return value;
  }

  public int read(byte[] bytes, int start, int size) throws IOException {
    budget.remaining();
    int n = in.read(bytes, start, size);
    advance(n);
    return n;
  }

  static long length(Response r) {
    try {
      return Long.parseLong(r.header("Content-Length"));
    } catch (NumberFormatException ignored) {
      return -1;
    }
  }
}
