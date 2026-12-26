package io.github.docweavekit.apibridge;

import java.io.*;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

public final class JdkTransport {
  private JdkTransport() {}

  public static HttpTransport.Factory factory() {
    return factory(null);
  }

  public static HttpTransport.Factory factory(Executor executor) {
    return (tls, connect) -> {
      HttpClient.Builder builder =
          HttpClient.newBuilder()
              .sslContext(tls)
              .connectTimeout(Duration.ofMillis(connect))
              .followRedirects(HttpClient.Redirect.NEVER);
      if (executor != null) builder.executor(executor);
      HttpClient client = builder.build();
      return new HttpTransport() {
        public Response execute(WireRequest r) throws IOException, InterruptedException {
          HttpRequest.Builder b =
              HttpRequest.newBuilder(r.uri)
                  .timeout(Duration.ofMillis(Math.min(r.readMillis, r.remainingMillis)));
          r.headers.forEach(b::header);
          AtomicBoolean opened = new AtomicBoolean();
          HttpRequest.BodyPublisher body =
              r.body == null
                  ? HttpRequest.BodyPublishers.noBody()
                  : HttpRequest.BodyPublishers.ofInputStream(
                      () -> opened.compareAndSet(false, true) ? r.body : null);
          if (r.length > 0) body = HttpRequest.BodyPublishers.fromPublisher(body, r.length);
          HttpResponse<InputStream> result =
              client.send(
                  b.method(r.method, body).build(), HttpResponse.BodyHandlers.ofInputStream());
          return new Response(result.statusCode(), result.headers().map(), result.body(), null);
        }

        public void close() throws IOException {
          if (client instanceof AutoCloseable)
            try {
              // Java 21+ close waits for open bodies. Initiate orderly shutdown without blocking
              // the caller.
              HttpClient.class.getMethod("shutdown").invoke(client);
            } catch (Exception e) {
              throw new IOException(e);
            }
        }
      };
    };
  }
}
