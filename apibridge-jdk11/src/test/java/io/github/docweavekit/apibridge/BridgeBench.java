package io.github.docweavekit.apibridge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;

/** Smoke benchmark. Run on a fixed heap, outside normal unit tests. */
public final class BridgeBench {
  private static volatile Object sink;

  interface Run {
    Object run() throws Exception;
  }

  static void time(String label, int n, Run run) throws Exception {
    for (int i = 0; i < Math.min(100, n); i++) sink = run.run();
    long start = System.nanoTime();
    for (int i = 0; i < n; i++) sink = run.run();
    System.out.printf(
        Locale.ROOT,
        "%s  %,d calls  %.3f us/call%n",
        label,
        n,
        (System.nanoTime() - start) / 1000.0 / n);
  }

  public static void main(String[] args) throws Exception {
    HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    s.createContext(
        "/",
        e -> {
          byte[] data = "{\"value\":42}".getBytes();
          e.sendResponseHeaders(200, data.length);
          e.getResponseBody().write(data);
          e.close();
        });
    s.start();
    String url = "http://127.0.0.1:" + s.getAddress().getPort() + "/";
    try (ApiClient c =
        ApiBridge.builder()
            .baseUrl(url)
            .allowPlainHttp()
            .transport(JdkTransport.factory())
            .jsonCodec(new JacksonCodec())
            .build()) {
      HttpClient nativeClient = HttpClient.newHttpClient();
      ObjectMapper mapper = new ObjectMapper();
      time(
          "Native JDK + Jackson",
          400,
          () ->
              mapper.readValue(
                  nativeClient
                      .send(
                          HttpRequest.newBuilder(URI.create(url)).build(),
                          HttpResponse.BodyHandlers.ofByteArray())
                      .body(),
                  Map.class));
      time("ApiBridge JDK + Jackson", 400, () -> c.get("/").asMap());
    } finally {
      s.stop(0);
    }
    AtomicInteger calls = new AtomicInteger();
    AtomicLong seconds = new AtomicLong();
    Clock clock =
        new Clock() {
          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
          }

          public Instant instant() {
            return Instant.ofEpochSecond(seconds.get());
          }
        };
    try (ApiClient c =
        ClientTest.client(r -> ClientTest.reply(200, ""))
            .clock(clock)
            .auth(
                (ctx, old) ->
                    new Token(
                        Map.of("Key", "v" + calls.incrementAndGet()),
                        ctx.now().plusSeconds(60),
                        null))
            .build()) {
      time(
          "authenticate (warm)",
          100000,
          () -> {
            c.authenticate();
            return c;
          });
      seconds.set(61);
      ExecutorService pool = Executors.newFixedThreadPool(100);
      try {
        AtomicLong start = new AtomicLong();
        CyclicBarrier barrier = new CyclicBarrier(101, () -> start.set(System.nanoTime()));
        List<Future<?>> done = new ArrayList<>();
        for (int i = 0; i < 100; i++)
          done.add(
              pool.submit(
                  () -> {
                    barrier.await();
                    c.authenticate();
                    return null;
                  }));
        barrier.await();

        for (Future<?> result : done) result.get(10, TimeUnit.SECONDS);
        System.out.println(
            "100 concurrent expiry checks: "
                + (System.nanoTime() - start.get()) / 1000
                + " us, loads="
                + (calls.get() - 1));
        if (calls.get() != 2) throw new AssertionError();
      } finally {
        pool.shutdownNow();
      }
    }
    AtomicInteger page = new AtomicInteger();
    try (ApiClient c =
        ClientTest.client(
                r -> {
                  if (r.uri.getPath().equals("/file"))
                    return new Response(
                        200,
                        Map.of(),
                        new InputStream() {
                          long remaining = 128L << 20;

                          public int read() {
                            throw new AssertionError();
                          }

                          public int read(byte[] b, int off, int len) {
                            if (remaining == 0) return -1;
                            int n = (int) Math.min(remaining, len);
                            remaining -= n;
                            return n;
                          }
                        },
                        null);
                  int from = page.getAndIncrement() * 500;
                  return ClientTest.reply(
                      200,
                      IntStream.range(from, from + 500)
                          .boxed()
                          .collect(Collectors.toList())
                          .toString());
                })
            .build()) {
      long count =
          c.get("/").paginate(PaginationStrategy.pageNumber("p", 1)).limits(1000, 500000).stream(
                  Integer.class)
              .count();
      long size = c.get("/file").downloadTo(OutputStream.nullOutputStream());
      if (count != 500000 || size != (128L << 20)) throw new AssertionError();
      System.out.println(
          "rows=" + count + " bytes=" + size + " maxHeap=" + Runtime.getRuntime().maxMemory());
    }
  }
}
