package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class SessionTest {
  private static Session session(AuthenticationProvider p) {
    return new Session(p, Clock.systemUTC(), Duration.ZERO, Duration.ofSeconds(2));
  }

  private static Budget budget() {
    return new Budget(5000, () -> {});
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(5, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  @Test
  public void successAndFailureFanout() throws Exception {
    for (boolean fail : new boolean[] {true, false}) {
      AtomicInteger calls = new AtomicInteger();
      CountDownLatch start = new CountDownLatch(100);
      Session s =
          session(
              (ctx, old) -> {
                calls.incrementAndGet();
                await(start);
                if (fail) throw new IllegalStateException();
                return Token.header("key", "v");
              });
      ExecutorService pool = Executors.newFixedThreadPool(100);
      try {
        List<Future<Object>> results = new ArrayList<>();
        for (int i = 0; i < 100; i++)
          results.add(
              pool.submit(
                  () -> {
                    start.countDown();
                    try {
                      return s.get(budget(), null, null);
                    } catch (ApiException e) {
                      return e;
                    }
                  }));
        Object first = results.get(0).get(8, TimeUnit.SECONDS);
        assertEquals(fail, first instanceof ApiException);
        for (Future<Object> f : results) assertSame(first, f.get(8, TimeUnit.SECONDS));
        assertEquals(1, calls.get());
        if (!fail) {
          Session.Snapshot stale = s.current();
          Session.Snapshot latest = s.get(budget(), null, stale);
          assertSame(latest, s.get(budget(), null, stale));
          assertEquals(2, calls.get());
        }
      } finally {
        pool.shutdownNow();
      }
    }
  }

  @Test
  public void invalidationAndClosePreventPublication() throws Exception {
    for (boolean close : new boolean[] {true, false}) {
      CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
      Session s =
          session(
              (ctx, old) -> {
                started.countDown();
                await(release);
                return Token.header("key", "v");
              });
      ExecutorService pool = Executors.newFixedThreadPool(3);
      try {
        Future<?> leader = pool.submit(() -> s.get(budget(), null, null));
        await(started);
        AtomicInteger checks = new AtomicInteger();
        Future<?> interrupted =
            pool.submit(
                () -> {
                  try {
                    s.get(
                        new Budget(
                            2000,
                            () -> {
                              if (checks.incrementAndGet() > 1) Thread.currentThread().interrupt();
                            }),
                        null,
                        null);
                    fail();
                  } catch (ApiException e) {
                    assertEquals(ApiException.Kind.CANCELLED, e.kind);
                    assertTrue(Thread.interrupted());
                  }
                });
        interrupted.get(3, TimeUnit.SECONDS);
        CountDownLatch waiting = new CountDownLatch(2);
        Future<?> waiter =
            pool.submit(() -> s.get(new Budget(2000, waiting::countDown), null, null));
        await(waiting);
        s.invalidate(close);
        assertThrows(ExecutionException.class, () -> waiter.get(2, TimeUnit.SECONDS));
        release.countDown();
        assertThrows(ExecutionException.class, () -> leader.get(2, TimeUnit.SECONDS));
        assertNull(s.current());
      } finally {
        release.countDown();
        pool.shutdownNow();
      }
    }
  }
}
