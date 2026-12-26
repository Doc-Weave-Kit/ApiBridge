package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class RecoveryTest {
  @Test
  public void expiryAndFallback() {
    AtomicLong now = new AtomicLong();
    Clock clock =
        new Clock() {
          public Instant instant() {
            return Instant.ofEpochSecond(now.get());
          }

          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
          }
        };
    AtomicInteger logins = new AtomicInteger(), refreshes = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  if (r.uri.getPath().equals("/login")) {
                    logins.incrementAndGet();
                    return ClientTest.reply(
                        200, "{\"key\":\"k\",\"refresh\":\"r\",\"seconds\":60}");
                  }
                  assertEquals("r", r.headers.get("Refresh"));
                  if (refreshes.incrementAndGet() == 1)
                    return ClientTest.reply(200, "{\"key\":\"k2\",\"seconds\":60}");
                  return ClientTest.reply(401, "");
                })
            .clock(clock)
            .refreshAhead(Duration.ofSeconds(5))
            .auth(
                Login.login("/login")
                    .tokenPath("key")
                    .tokenHeader("K")
                    .expiresInPath("seconds")
                    .refresh("refresh", r -> new LoginRequest("/renew").header("Refresh", r), true)
                    .build())
            .build()) {
      c.authenticate();
      now.set(54);
      c.authenticate();
      assertEquals(0, refreshes.get());
      now.set(55);
      c.authenticate();
      assertEquals(1, refreshes.get());
      assertEquals(1, logins.get());
      now.set(110);
      c.authenticate();
      assertEquals(2, logins.get());
      assertEquals(2, refreshes.get());
    }
  }

  @Test
  public void stale401() throws Exception {
    CountDownLatch first = new CountDownLatch(1), release = new CountDownLatch(1);
    AtomicInteger calls = new AtomicInteger();
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  if ("old".equals(r.headers.get("Key"))) {
                    if ("/slow".equals(r.uri.getPath())) {
                      first.countDown();
                      assertTrue(release.await(5, TimeUnit.SECONDS));
                    }
                    return ClientTest.reply(401, "");
                  }
                  return ClientTest.reply(200, "success");
                })
            .auth((ctx, prev) -> Token.header("Key", calls.incrementAndGet() == 1 ? "old" : "new"))
            .build()) {
      Future<String> slow = pool.submit(() -> c.get("/slow").asString());
      assertTrue(first.await(5, TimeUnit.SECONDS));
      assertEquals("success", c.get("/fast").asString());
      release.countDown();
      assertEquals("success", slow.get(5, TimeUnit.SECONDS));
      assertEquals(2, calls.get());
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }
}
