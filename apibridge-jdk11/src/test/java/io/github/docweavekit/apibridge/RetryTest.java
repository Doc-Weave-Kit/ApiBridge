package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;
import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class RetryTest {
  @Test
  public void limited() {
    AtomicInteger calls = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  calls.incrementAndGet();
                  if (r.uri.getPath().equals("/tls"))
                    throw new javax.net.ssl.SSLHandshakeException("bad");
                  if (r.uri.getPath().equals("/wait"))
                    return new Response(429, Map.of("Retry-After", List.of("100")), null, null);
                  return ClientTest.reply(503, "");
                })
            .retry(RetryPolicy.bounded(3, Duration.ZERO, Duration.ZERO))
            .build()) {
      assertEquals(RETRIES, assertThrows(ApiException.class, () -> c.get("/").asVoid()).kind);
      assertEquals(3, calls.getAndSet(0));
      assertEquals(HTTP, assertThrows(ApiException.class, () -> c.post("/").asVoid()).kind);
      assertEquals(1, calls.getAndSet(0));
      assertEquals(DEADLINE, assertThrows(ApiException.class, () -> c.get("/wait").asVoid()).kind);
      assertEquals(1, calls.getAndSet(0));
      assertEquals(TLS, assertThrows(ApiException.class, () -> c.get("/tls").asVoid()).kind);
      assertEquals(1, calls.get());
    }
  }
}
