package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class EventTest {
  @Test
  public void privacy() {
    List<ExchangeEvent> events = new ArrayList<>();
    try (ApiClient c =
        ClientTest.client(r -> ClientTest.reply(401, "secret\r\n"))
            .before(events::add)
            .after(events::add)
            .auth(
                Login.login("/secret")
                    .header("custom", "secret")
                    .tokenPath("key")
                    .tokenHeader("X")
                    .build())
            .build()) {
      ApiException e =
          assertThrows(
              ApiException.class,
              () ->
                  c.get("/secret").query("token", "secret").header("Cookie", "secret").asString());
      assertEquals(2, events.size());
      assertTrue(events.get(1).login);
      assertEquals(e.requestId, events.get(1).requestId);
      assertEquals(401, events.get(1).status);
      for (String message : List.of(events.toString(), e.toString(), e.excerpt)) {
        assertFalse(message.contains("secret"));
        assertFalse(message.contains("\n"));
      }
    }
  }
}
