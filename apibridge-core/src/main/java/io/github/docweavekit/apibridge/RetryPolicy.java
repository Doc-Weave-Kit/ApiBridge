package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

public final class RetryPolicy {
  final int attempts;
  final long base, max;
  final IntPredicate statuses;
  final Predicate<ApiException.Kind> failures;
  static final RetryPolicy NONE = bounded(1, Duration.ZERO, Duration.ZERO);

  private RetryPolicy(
      int attempts,
      long base,
      long max,
      IntPredicate statuses,
      Predicate<ApiException.Kind> failures) {
    if (attempts < 1 || base < 0 || max < base || max > Integer.MAX_VALUE)
      throw new IllegalArgumentException("Invalid retry bounds");
    this.attempts = attempts;
    this.base = base;
    this.max = max;
    this.statuses = statuses;
    this.failures = failures;
  }

  public static RetryPolicy bounded(int attempts, Duration initial, Duration maximum) {
    return new RetryPolicy(
        attempts,
        initial.toMillis(),
        maximum.toMillis(),
        s -> s == 429 || s == 502 || s == 503 || s == 504,
        k -> k == CONNECT_TIMEOUT || k == READ_TIMEOUT || k == TRANSPORT);
  }

  public RetryPolicy statuses(IntPredicate predicate) {
    return new RetryPolicy(attempts, base, max, predicate, failures);
  }

  public RetryPolicy failures(Predicate<ApiException.Kind> predicate) {
    return new RetryPolicy(attempts, base, max, statuses, predicate);
  }

  boolean retry(ApiException.Kind k) {
    return (k == CONNECT_TIMEOUT || k == READ_TIMEOUT || k == TRANSPORT || k == POOL_TIMEOUT)
        && failures.test(k);
  }

  void pause(int retry, String after, Clock clock, Budget budget, ApiException last) {
    if (retry >= attempts) throw budget.fail(RETRIES, last.status, last);
    long bound = Math.min(max, base << Math.min(30, retry - 1));
    long delay = ThreadLocalRandom.current().nextLong(bound + 1);
    if (after != null) {
      try {
        long lower =
            after.matches("[0-9]+")
                ? Math.multiplyExact(Long.parseLong(after), 1000L)
                : Duration.between(
                        clock.instant(),
                        ZonedDateTime.parse(after, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant())
                    .toMillis();
        delay = Math.max(delay, lower);
      } catch (DateTimeParseException ignored) {
      } catch (ArithmeticException | NumberFormatException overflow) {
        throw budget.fail(DEADLINE, last.status, last);
      }
    }
    if (delay >= budget.remaining()) throw budget.fail(DEADLINE, last.status, last);
    while (delay > 0) {
      long step = Math.min(50, delay);
      try {
        Thread.sleep(step);
      } catch (InterruptedException e) {
        throw budget.interrupted(e);
      }
      delay -= step;
      budget.remaining();
    }
  }
}
