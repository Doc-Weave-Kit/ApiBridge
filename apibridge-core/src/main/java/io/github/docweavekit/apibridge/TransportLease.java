package io.github.docweavekit.apibridge;

import java.io.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

final class TransportLease implements Closeable {
  final HttpTransport transport;
  final boolean owned;
  final AtomicBoolean closed = new AtomicBoolean();

  TransportLease(HttpTransport transport, boolean owned) {
    this.transport = Objects.requireNonNull(transport);
    this.owned = owned;
  }

  public void close() throws IOException {
    if (closed.compareAndSet(false, true) && owned) transport.close();
  }
}
