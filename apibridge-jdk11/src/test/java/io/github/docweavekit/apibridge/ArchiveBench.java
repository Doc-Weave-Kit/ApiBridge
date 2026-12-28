package io.github.docweavekit.apibridge;

import com.sun.net.httpserver.HttpServer;
import io.github.docweavekit.apibridge.archive.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.*;

/** Standalone synthetic smoke benchmark. Run in a fresh VM with -Xmx64m. */
public final class ArchiveBench {
  private static final int MIB = 1 << 20;
  private static final long SIZE = 128L * MIB;

  private static void generate(Path source) throws Exception {
    byte[] block = new byte[MIB];
    Random random = new Random(42);
    for (int i = 0; i < block.length; i++)
      block[i] = (byte) (i % 32 == 31 ? '\n' : i % 8 == 7 ? ',' : '0' + random.nextInt(10));
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(source))) {
      zip.setLevel(0);
      for (int i = 0; i < 4; i++) {
        zip.putNextEntry(new ZipEntry(i + ".csv.gz"));
        try (GZIPOutputStream gzip =
            new GZIPOutputStream(
                new FilterOutputStream(zip) {
                  public void write(byte[] b, int off, int n) throws IOException {
                    out.write(b, off, n);
                  }

                  public void close() {}
                },
                65536)) {
          for (int j = 0; j < 32; j++) gzip.write(block);
        }
        zip.closeEntry();
      }
    }
  }

  private static long raw(Path source, Path dir) throws Exception {
    long total = 0;
    try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(source))) {
      for (int i = 0; i < 4; i++) {
        zip.getNextEntry();
        Path tmp = dir.resolve("raw.gz");
        Files.copy(zip, tmp);
        try (InputStream in = new GZIPInputStream(Files.newInputStream(tmp), 32768)) {
          total += Files.copy(in, dir.resolve("raw" + i));
        }
        Files.delete(tmp);
      }
    }
    return total;
  }

  private static void time(String label, long start, long bytes) {
    double s = (System.nanoTime() - start) / 1e9;
    System.out.printf(Locale.ROOT, "%s: %.3f s, %.1f MiB/s%n", label, s, bytes / MIB / s);
  }

  public static void main(String[] args) throws Exception {
    Path dir = Files.createTempDirectory("archive-bench-"),
        source = dir.resolve("source.zip"),
        root = dir.resolve("report.zip");
    HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    try {
      generate(source);
      http.createContext(
          "/",
          ex -> {
            ex.sendResponseHeaders(200, Files.size(source));
            try (OutputStream out = ex.getResponseBody()) {
              Files.copy(source, out);
            }
          });
      http.start();
      try (ApiClient client =
          ApiBridge.builder()
              .baseUrl("http://127.0.0.1:" + http.getAddress().getPort())
              .allowPlainHttp()
              .transport(JdkTransport.factory())
              .build()) {
        long start = System.nanoTime();
        long bytes = client.get("/").download().to(root).execute();
        time("download", start, bytes);
        System.out.println("root=" + bytes);
      }
      long start = System.nanoTime();
      if (raw(root, dir) != SIZE) throw new AssertionError();
      time("raw JDK", start, SIZE);
      start = System.nanoTime();
      ExtractResult r =
          Archives.open(root)
              .extractTo(dir.resolve("out"))
              .recursive()
              .flatten()
              .deleteSource()
              .execute();
      time("extract", start, r.getOutputBytes());
      if (r.getOutputBytes() != SIZE || r.getFiles().size() != 4 || r.getWorkingBytes() != 0)
        throw new AssertionError();
      System.out.println("decoded=" + r.getTotalBytes() + " peakWork=" + r.getPeakWorkingBytes());
      AtomicLong stop = new AtomicLong();
      try {
        Archives.open(source)
            .extractTo(dir.resolve("cancel"))
            .recursive()
            .deleteSource()
            .onProgress(
                p -> {
                  if (p.decodedBytes >= 16 * MIB) stop.compareAndSet(0, System.nanoTime());
                })
            .cancellation(
                () -> {
                  if (stop.get() != 0) throw new IllegalStateException();
                })
            .execute();
        throw new AssertionError();
      } catch (ArchiveException e) {
        if (e.kind != ArchiveException.Kind.CANCELLED || Files.exists(dir.resolve("cancel")))
          throw e;
        System.out.println("cancelThroughRollbackUs=" + (System.nanoTime() - stop.get()) / 1000);
      }
    } finally {
      http.stop(0);
      try (java.util.stream.Stream<Path> tree = Files.walk(dir)) {
        for (Path p : tree.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(p);
      }
    }
  }
}
