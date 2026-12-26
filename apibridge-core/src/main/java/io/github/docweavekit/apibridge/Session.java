package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Snapshot identity distinguishes stale rejections even for providers returning the same Token. */
final class Session {
  static final class Snapshot {
    final Token token;
    final long generation;

    Snapshot(Token token, long generation) {
      this.token = token;
      this.generation = generation;
    }
  }

  final AuthenticationProvider provider;
  private final Clock clock;
  private final Duration ahead;
  private final long cooldown;
  private volatile Snapshot current;
  private volatile boolean closed;
  private long generation;
  private CompletableFuture<Snapshot> flight;
  private ApiException failure;
  private long resume;

  Session(AuthenticationProvider provider, Clock clock, Duration ahead, Duration cooldown) {
    this.provider = provider;
    this.clock = clock;
    this.ahead = ahead;
    this.cooldown = cooldown.toNanos();
  }

  private boolean usable(Snapshot snapshot, Instant now) {
    return snapshot != null
        && (snapshot.token.expiry == null || now.plus(ahead).isBefore(snapshot.token.expiry));
  }

  Snapshot current() {
    return current;
  }

  Snapshot get(Budget b, AuthenticationProvider.Context context, Snapshot rejected) {
    b.remaining();
    if (closed) throw b.fail(CLOSED, 0, null);
    Snapshot observed = current;
    Instant now = clock.instant();
    if (observed != rejected && usable(observed, now)) return observed;
    CompletableFuture<Snapshot> future;
    boolean leader;
    synchronized (this) {
      if (closed) throw b.fail(CLOSED, 0, null);
      observed = current;
      if (observed != rejected && usable(observed, now)) return observed;
      if (failure != null && System.nanoTime() - resume < 0) throw failure;
      leader = flight == null;
      if (leader) {
        flight = new CompletableFuture<>();
        current = null;
      }
      future = flight;
    }
    if (leader) {
      try {
        Token token =
            Objects.requireNonNull(
                provider.authenticate(context, observed == null ? null : observed.token));
        b.remaining();
        if (token.expiry != null && !clock.instant().isBefore(token.expiry))
          throw b.fail(AUTH, 0, null);
        synchronized (this) {
          if (flight == future) {
            current = new Snapshot(token, ++generation);
            failure = null;
            flight = null;
            future.complete(current);
          }
        }
      } catch (Throwable cause) {
        ApiException error =
            cause instanceof ApiException ? (ApiException) cause : b.fail(AUTH, 0, cause);
        synchronized (this) {
          if (flight == future) {
            flight = null;
            if (error.kind != CANCELLED && error.kind != DEADLINE) {
              failure = error;
              resume = System.nanoTime() + cooldown;
            }
            future.completeExceptionally(error);
          }
        }
        if (cause instanceof Error) throw (Error) cause;
      }
    }
    for (; ; ) {
      try {
        return future.get(Math.min(50, b.remaining()), TimeUnit.MILLISECONDS);
      } catch (TimeoutException poll) {
        /* check cancellation without cancelling the leader */
      } catch (InterruptedException e) {
        throw b.interrupted(e);
      } catch (ExecutionException e) {
        throw (ApiException) e.getCause();
      }
    }
  }

  synchronized void reject(Snapshot rejected) {
    if (current == rejected) current = null;
  }

  synchronized void invalidate(boolean close) {
    closed |= close;
    current = null;
    failure = null;
    if (flight != null) {
      flight.completeExceptionally(new ApiException(closed ? CLOSED : AUTH, "session", 0, null));
      flight = null;
    }
  }
}
