package io.github.docweavekit.apibridge;

import java.io.*;
import java.util.*;

/** A live response. Closing the body releases the response as well. */
public final class Response implements Closeable {
  public final int status;
  public final Map<String, List<String>> headers;
  public final InputStream body;

  public Response(
      int status, Map<String, List<String>> headers, InputStream body, Closeable release) {
    this.status = status;
    Map<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    headers.forEach((k, v) -> copy.put(k, Collections.unmodifiableList(new ArrayList<>(v))));
    this.headers = Collections.unmodifiableMap(copy);
    this.body =
        new FilterInputStream(body == null ? new ByteArrayInputStream(new byte[0]) : body) {
          private boolean closed;

          @Override
          public synchronized void close() throws IOException {
            if (!closed) {
              closed = true;
              try (Closeable resource = release) {
                super.close();
              }
            }
          }
        };
  }

  public String header(String name) {
    List<String> values = headers.get(name);
    return values == null || values.isEmpty() ? null : values.get(0);
  }

  public boolean successful() {
    return status >= 200 && status < 300;
  }

  @Override
  public void close() throws IOException {
    body.close();
  }
}
