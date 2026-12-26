package io.github.docweavekit.apibridge;

import java.io.*;
import javax.net.ssl.SSLContext;

/** Synchronous. Implementations must disable automatic redirects, retries and cookie sharing. */
public interface HttpTransport extends Closeable {
  Response execute(WireRequest request) throws IOException, InterruptedException;

  @Override
  default void close() throws IOException {}

  /** A client owns the result. Factories may configure a pool or a managed executor. */
  interface Factory {
    HttpTransport create(SSLContext tls, int connectMillis);
  }
}
