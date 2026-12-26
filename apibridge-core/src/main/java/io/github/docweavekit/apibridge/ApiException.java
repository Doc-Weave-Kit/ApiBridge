package io.github.docweavekit.apibridge;

import java.io.*;
import java.net.*;
import javax.net.ssl.*;

public final class ApiException extends RuntimeException {
  public enum Kind {
    TRANSPORT,
    CONNECT_TIMEOUT,
    READ_TIMEOUT,
    POOL_TIMEOUT,
    DEADLINE,
    TLS,
    HTTP,
    AUTH,
    BUSINESS,
    JSON,
    MISSING_PATH,
    EMPTY_BODY,
    TOO_LARGE,
    CANCELLED,
    CLOSED,
    RETRIES,
    PAGING
  }

  public final Kind kind;
  public final int status;
  public final String requestId;
  public final String excerpt;

  ApiException(Kind k, String id, int status, Throwable cause) {
    super(k + " (request " + id + ", status " + status + ")", cause);
    this.kind = k;
    this.status = status;
    requestId = id;
    excerpt = status == 0 ? "" : "[redacted]";
  }

  static Kind classify(IOException e) {
    for (Throwable c = e; c != null; c = c.getCause()) {
      if (c instanceof SSLException
          || c instanceof java.security.cert.CertificateException
          || c instanceof SSLPeerUnverifiedException) return Kind.TLS;
    }
    String name = e.getClass().getSimpleName();
    if (name.equals("ConnectionPoolTimeoutException")
        || name.equals("ConnectionRequestTimeoutException")) return Kind.POOL_TIMEOUT;
    if (name.contains("ConnectTimeout")
        || e instanceof ConnectException
            && String.valueOf(e.getMessage())
                .toLowerCase(java.util.Locale.ROOT)
                .contains("timed out")) return Kind.CONNECT_TIMEOUT;
    if (e instanceof SocketTimeoutException || name.equals("HttpTimeoutException"))
      return Kind.READ_TIMEOUT;
    if (Thread.currentThread().isInterrupted()) return Kind.CANCELLED;
    return Kind.TRANSPORT;
  }
}
