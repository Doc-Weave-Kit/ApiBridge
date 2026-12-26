package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.util.*;
import java.util.concurrent.*;

final class Budget {
  int retries, recoveries;
  final String id = UUID.randomUUID().toString();
  final long start = System.nanoTime();
  final long deadline;
  final CancellationCheck cancel;

  Budget(int millis, CancellationCheck cancel) {
    deadline = start + TimeUnit.MILLISECONDS.toNanos(millis);
    this.cancel = cancel;
  }

  ApiException fail(ApiException.Kind kind, int status, Throwable cause) {
    return new ApiException(kind, id, status, cause);
  }

  int remaining() {
    if (Thread.currentThread().isInterrupted()) throw fail(CANCELLED, 0, null);
    try {
      cancel.check();
    } catch (RuntimeException e) {
      throw fail(CANCELLED, 0, e);
    }
    long ns = deadline - System.nanoTime();
    if (ns <= 0) throw fail(DEADLINE, 0, null);
    return (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(ns));
  }

  ApiException interrupted(InterruptedException e) {
    Thread.currentThread().interrupt();
    return fail(CANCELLED, 0, e);
  }
}
