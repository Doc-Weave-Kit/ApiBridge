package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class StreamTest {
  @Test
  public void download() throws Exception {
    Path dir = Files.createTempDirectory("bridge");
    Path dest = dir.resolve("report");
    AtomicInteger releases = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r ->
                    new Response(
                        200,
                        Map.of(),
                        new ByteArrayInputStream(new byte[100000]),
                        releases::incrementAndGet))
            .maxResponseBytes(20)
            .build()) {
      assertEquals(
          ApiException.Kind.TOO_LARGE,
          assertThrows(ApiException.class, () -> c.get("/").asBytes()).kind);
      Files.writeString(dest, "original");
      AtomicBoolean cancel = new AtomicBoolean();
      assertThrows(
          ApiException.class,
          () ->
              c.get("/")
                  .cancellation(
                      () -> {
                        if (cancel.get()) throw new IllegalStateException();
                      })
                  .onProgress(
                      (n, t) -> {
                        assertEquals(-1, t);
                        cancel.set(true);
                      })
                  .downloadTo(dest));
      assertEquals("original", Files.readString(dest));
      assertEquals(100000, c.get("/").downloadTo(dest));
      ByteArrayOutputStream out =
          new ByteArrayOutputStream() {
            public void close() {
              fail();
            }
          };
      assertEquals(100000, c.get("/").downloadTo(out));
      assertEquals(4, releases.get());
      Download job = c.get("/").download().to(dest);
      assertEquals(4, releases.get());
      assertEquals(100000, job.execute());
      assertEquals(5, releases.get());
    } finally {
      Files.deleteIfExists(dest);
      Files.delete(dir);
    }
  }

  @Test
  public void arraysAndMultipart() throws Exception {
    Path file = Files.createTempFile("upload", ".txt");
    Files.writeString(file, "payload");
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  if (r.body != null) {
                    String data = new String(r.body.readAllBytes());
                    assertTrue(data.contains("payload"));
                    assertTrue(data.contains("name=\"note\""));
                  }
                  return ClientTest.reply(200, "[1,2,3]");
                })
            .maxResponseBytes(1)
            .build()) {
      List<Integer> items = new ArrayList<>();
      c.post("/")
          .multipart(Multipart.multipart().field("note", "n").file("file", file, "text/plain"))
          .forEachJson(Integer.class, items::add);
      assertEquals(List.of(1, 2, 3), items);
    } finally {
      Files.delete(file);
    }
  }
}
