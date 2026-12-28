package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import com.sun.net.httpserver.*;
import io.github.docweavekit.apibridge.archive.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.GZIPOutputStream;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

public class ArchiveDownloadTest {
  @Rule public TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void adapters() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
      out.write(42);
    }
    byte[] payload = bytes.toByteArray();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    AtomicInteger calls = new AtomicInteger();
    server.createContext(
        "/",
        e -> {
          calls.incrementAndGet();
          e.sendResponseHeaders(200, payload.length);
          try (OutputStream out = e.getResponseBody()) {
            out.write(payload);
          }
        });
    server.start();
    try {
      for (HttpTransport.Factory factory : AdapterTest.adapters) {
        try (ApiClient client =
            AdapterTest.builder(server, factory, "127.0.0.1").allowPlainHttp().build()) {
          Path dir = folder.newFolder().toPath(),
              root = dir.resolve("data.gz"),
              dest = dir.resolve("out");
          AtomicLong read = new AtomicLong();
          List<Phase> phases = new ArrayList<>();
          int before = calls.get();
          Extraction job =
              client
                  .get("/")
                  .onProgress((n, t) -> read.set(n))
                  .download()
                  .to(root)
                  .extractTo(dest)
                  .onProgress(p -> phases.add(p.phase))
                  .deleteSource();
          assertEquals(before, calls.get());
          ExtractResult r = job.execute();
          assertEquals(before + 1, calls.get());
          assertEquals(payload.length, read.get());
          assertEquals(payload.length, r.getDownloadBytes());
          assertEquals(1, r.getTotalBytes());
          assertEquals(payload.length + 1, r.getPeakWorkingBytes());
          assertEquals(0, r.getWorkingBytes());
          assertFalse(Files.exists(root));
          assertEquals(42, Files.readAllBytes(dest.resolve("data"))[0]);
          assertTrue(phases.containsAll(Arrays.asList(Phase.values())));
        }
      }
    } finally {
      server.stop(0);
    }
  }

  @Test
  public void noReplayOrPrematureRequests() throws Exception {
    Path dir = folder.newFolder().toPath(),
        root = dir.resolve("data.gz"),
        dest = dir.resolve("out");
    AtomicInteger calls = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  calls.incrementAndGet();
                  return ClientTest.reply(200, "not an archive");
                })
            .build()) {
      Extraction job = c.get("/").download().to(root).extractTo(dest).deleteSource();
      assertEquals(
          ArchiveException.Kind.UNSUPPORTED,
          assertThrows(ArchiveException.class, () -> job.format(ArchiveFormat.SEVEN_Z).execute())
              .kind);
      assertEquals(0, calls.get());
      assertFalse(Files.exists(root));
      ArchiveException fail =
          assertThrows(
              ArchiveException.class,
              () -> c.get("/").download().to(root).extractTo(dest).deleteSource().execute());
      assertEquals(Phase.EXTRACT, fail.phase);
      assertEquals(root, fail.root);
      assertEquals(1, calls.get());
      assertEquals("not an archive", Files.readString(root));
      assertFalse(Files.exists(dest));
    }
    byte[] seven = {55, 122, (byte) 188, (byte) 175, 39, 28};
    try (ApiClient c =
        ClientTest.client(r -> new Response(200, Map.of(), new ByteArrayInputStream(seven), null))
            .build()) {
      assertEquals(
          ArchiveException.Kind.UNSUPPORTED,
          assertThrows(
                  ArchiveException.class,
                  () -> c.get("/").download().to(root).extractTo(dest).execute())
              .kind);
      assertArrayEquals(seven, Files.readAllBytes(root));
    }
  }

  @Test
  public void failedDownloadKeepsOriginal() throws Exception {
    Path dir = folder.newFolder().toPath(),
        root = Files.writeString(dir.resolve("data.gz"), "old"),
        dest = dir.resolve("out");
    try (ApiClient c = ClientTest.client(r -> ClientTest.reply(404, "missing")).build()) {
      assertEquals(
          ApiException.Kind.HTTP,
          assertThrows(
                  ApiException.class,
                  () -> c.get("/").download().to(root).extractTo(dest).execute())
              .kind);
    }
    try (ApiClient c = ClientTest.client(r -> ClientTest.reply(200, "abc")).build()) {
      AtomicBoolean stop = new AtomicBoolean();
      assertThrows(
          ArchiveException.class,
          () ->
              c.get("/")
                  .cancellation(
                      () -> {
                        if (stop.get()) throw new IllegalStateException();
                      })
                  .onProgress((n, t) -> stop.set(true))
                  .download()
                  .to(root)
                  .extractTo(dest)
                  .execute());
      assertEquals(
          ArchiveException.Kind.LIMIT,
          assertThrows(
                  ArchiveException.class,
                  () ->
                      c.get("/")
                          .download()
                          .to(root)
                          .extractTo(dest)
                          .limits(ExtractLimits.builder().maxWorkingBytes(2).build())
                          .execute())
              .kind);
    }
    assertFalse(Files.exists(dest));
    assertEquals("old", Files.readString(root));
    assertEquals(1, dir.toFile().list().length);
  }

  @Test
  public void recoverThenExtractOnce() throws Exception {
    AtomicInteger calls = new AtomicInteger(), logins = new AtomicInteger();
    Path dir = folder.newFolder().toPath();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
      out.write(42);
    }
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  switch (calls.incrementAndGet()) {
                    case 1:
                      return ClientTest.reply(401, "");
                    case 2:
                      return ClientTest.reply(503, "");
                    default:
                      return new Response(
                          200, Map.of(), new ByteArrayInputStream(bytes.toByteArray()), null);
                  }
                })
            .auth((ctx, old) -> Token.header("K", "k" + logins.incrementAndGet()))
            .retry(RetryPolicy.bounded(3, java.time.Duration.ZERO, java.time.Duration.ZERO))
            .build()) {
      assertEquals(
          1,
          c.get("/").download().to(dir.resolve("x.gz")).extractTo(dir).execute().getOutputBytes());
      assertEquals(2, logins.get());
      assertEquals(3, calls.get());
    }
  }
}
