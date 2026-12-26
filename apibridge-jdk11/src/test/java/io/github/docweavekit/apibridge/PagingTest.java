package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.PaginationStrategy.*;
import static org.junit.Assert.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.*;
import org.junit.Test;

public class PagingTest {
  @Test
  public void lazy() {
    AtomicInteger calls = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r ->
                    ClientTest.reply(
                        200, "{\"items\":[" + calls.incrementAndGet() + "],\"count\":2}"))
            .build()) {
      Pages pages =
          c.get("/")
              .paginate(pageNumber("page", 1))
              .size("size", 1)
              .records("items")
              .total("count");
      try (Stream<Integer> stream = pages.stream(Integer.class)) {
        assertEquals(0, calls.get());
        assertEquals(Integer.valueOf(1), stream.findFirst().get());
        assertEquals(1, calls.get());
      }
      List<List<Integer>> result = new ArrayList<>();
      pages.batches(Integer.class, 3, result::add);
      assertEquals(List.of(List.of(2, 3)), result);
    }
  }

  @Test
  public void guards() {
    try (ApiClient c =
        ClientTest.client(
                r -> ClientTest.reply(200, "{\"items\":[1],\"next\":\"https://other/path\"}"))
            .build()) {
      assertThrows(
          IllegalArgumentException.class,
          () ->
              c.get("/").paginate(nextUrl("next")).records("items").stream(Integer.class).count());
      for (PaginationStrategy strategy : List.of(cursor("c", "next"), offset("offset", 0))) {
        assertThrows(
            ApiException.class,
            () -> c.get("/").paginate(strategy).records("items").stream(Integer.class).count());
      }
    }
  }
}
