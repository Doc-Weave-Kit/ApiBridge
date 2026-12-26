package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class ReplayTest {
  @Test
  public void rejection() {
    for (String operation : List.of("GET", "POST", "PATCH", "OPT", "STREAM")) {
      AtomicInteger calls = new AtomicInteger(),
          login = new AtomicInteger(),
          close = new AtomicInteger();
      try (ApiClient c =
          ClientTest.client(
                  r -> {
                    calls.incrementAndGet();
                    return new Response(401, Map.of(), null, close::incrementAndGet);
                  })
              .auth(
                  (ctx, old) -> {
                    assertEquals(calls.get(), close.get());
                    return Token.header("K", "t" + login.incrementAndGet());
                  })
              .build()) {
        Request req =
            operation.equals("OPT")
                ? c.post("/").text("x").allowReplay()
                : operation.equals("STREAM")
                    ? c.put("/").stream(new ByteArrayInputStream(new byte[1])).allowReplay()
                    : c.request(operation, "/");
        assertEquals(ApiException.Kind.AUTH, assertThrows(ApiException.class, req::asVoid).kind);
        assertEquals(operation.equals("GET") || operation.equals("OPT") ? 2 : 1, calls.get());
        assertEquals(calls.get(), login.get());
        assertEquals(calls.get(), close.get());
      }
    }
  }

  @Test
  public void businessExpiry() {
    AtomicInteger calls = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r ->
                    r.uri.getPath().equals("/login")
                        ? ClientTest.reply(200, "{\"token\":\"k\"}")
                        : ClientTest.reply(
                            200,
                            calls.incrementAndGet() == 1
                                ? "{\"expired\":true}"
                                : "{\"expired\":false}"))
            .auth(
                Login.login("/login")
                    .tokenPath("token")
                    .tokenHeader("K")
                    .rejected(
                        (code, json) -> Boolean.TRUE.equals(JsonPath.get(json.get(), "expired")))
                    .build())
            .build()) {
      assertEquals(false, c.get("/").asMap().get("expired"));
      assertEquals(2, calls.get());
    }
  }
}
