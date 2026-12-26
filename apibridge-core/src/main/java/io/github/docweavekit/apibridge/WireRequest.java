package io.github.docweavekit.apibridge;

import java.io.*;
import java.net.URI;
import java.util.*;

/** One attempt. Stream ownership passes to the transport for the duration of execute. */
public final class WireRequest {
  public final String method;
  public final URI uri;
  public final Map<String, String> headers;
  public final InputStream body;
  public final long length;
  public final int connectMillis, readMillis, poolMillis, remainingMillis;

  WireRequest(
      String method,
      URI uri,
      Map<String, String> headers,
      InputStream body,
      long length,
      int connect,
      int read,
      int pool,
      int remaining) {
    this.method = method;
    this.uri = uri;
    this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
    this.body = body;
    this.length = length;
    connectMillis = Math.min(connect, remaining);
    readMillis = Math.min(read, remaining);
    poolMillis = Math.min(pool, remaining);
    remainingMillis = remaining;
  }
}
