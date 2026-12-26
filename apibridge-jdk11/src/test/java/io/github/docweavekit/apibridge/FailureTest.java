package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;
import static org.junit.Assert.*;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class FailureTest {
  @Test
  public void classifications() {
    assertEquals(CONNECT_TIMEOUT, ApiException.classify(new HttpConnectTimeoutException("")));
    assertEquals(READ_TIMEOUT, ApiException.classify(new SocketTimeoutException()));
    assertEquals(
        POOL_TIMEOUT,
        ApiException.classify(new org.apache.http.conn.ConnectionPoolTimeoutException()));
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  throw new InterruptedException();
                })
            .build()) {
      try {
        assertEquals(CANCELLED, assertThrows(ApiException.class, () -> c.get("/").asVoid()).kind);
      } finally {
        assertTrue(Thread.interrupted());
      }
    }
  }

  @Test
  public void ownership() {
    AtomicInteger count = new AtomicInteger();
    HttpTransport t =
        new HttpTransport() {
          public void close() {
            count.incrementAndGet();
          }

          public Response execute(WireRequest r) {
            throw new AssertionError();
          }
        };
    assertThrows(IllegalArgumentException.class, () -> ClientTest.client(t).tls(Tls.tls()).build());
    ClientTest.client(t).build().close();
    assertEquals(0, count.get());
    ApiClient c = ApiBridge.builder().baseUrl("https://local").transport((tls, ms) -> t).build();
    c.close();
    c.close();
    assertEquals(1, count.get());
    assertEquals(CLOSED, assertThrows(ApiException.class, () -> c.get("/").asVoid()).kind);
  }

  @Test
  public void rejectionId() {
    AtomicReference<String> id = new AtomicReference<>();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  id.set(r.headers.get("X-Request-ID"));
                  return ClientTest.reply(201, "{}");
                })
            .auth(Login.login("/").tokenPath("key").tokenHeader("k").success(json -> false).build())
            .build()) {
      ApiException e = assertThrows(ApiException.class, c::authenticate);
      assertEquals(id.get(), e.requestId);
      assertEquals(201, e.status);
      assertEquals(AUTH, e.kind);
    }
  }
}
