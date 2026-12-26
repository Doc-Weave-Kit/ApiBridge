package io.github.docweavekit.apibridge;

/** Allowlisted attempt metadata only. No headers, URL, body or exception text. */
public final class ExchangeEvent {
  public final String requestId, method;
  public final boolean login;
  public final int status, retries, recoveries;
  public final long sent, received, elapsedNanos;
  public final ApiException.Kind failure;

  ExchangeEvent(
      Budget b,
      Request r,
      int status,
      long sent,
      long received,
      long start,
      ApiException.Kind failure) {
    this.requestId = b.id;
    method = r.method;
    login = r.login;
    this.status = status;
    this.sent = sent;
    this.received = received;
    retries = b.retries;
    recoveries = b.recoveries;
    elapsedNanos = System.nanoTime() - start;
    this.failure = failure;
  }

  public String toString() {
    return "id="
        + requestId
        + " method="
        + method
        + " login="
        + login
        + " status="
        + status
        + " retries="
        + retries
        + " recoveries="
        + recoveries
        + " sent="
        + sent
        + " received="
        + received
        + " nanos="
        + elapsedNanos
        + " failure="
        + failure;
  }
}
