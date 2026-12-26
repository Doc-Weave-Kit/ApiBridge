package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.io.*;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.function.*;

public final class ApiClient implements AutoCloseable {
  final Origin origin;
  final int total, connect, pool, read, limit;
  final Headers headers = new Headers();
  final String extract;
  final Predicate<Object> success;
  private final Clock clock;
  private final RequestInterceptor before;
  private final ResponseInterceptor after;
  private final RetryPolicy policy;
  private final Session session;
  private final TransportLease lease;
  private final JsonCodec json;

  ApiClient(ApiBridge.Builder b) {
    origin = new Origin(b.base, b.http);
    headers.putAll(b.headers);
    total = b.total;
    connect = b.connect;
    pool = b.pool;
    read = b.read;
    limit = b.limit;
    json = b.codec;
    extract = b.extract;
    success = b.success;
    clock = b.clock;
    before = b.before;
    after = b.after;
    policy = b.retry;
    session = new Session(b.auth, clock, b.ahead, b.cooldown);
    lease = b.transport.open(connect, origin.base.getHost());
  }

  JsonCodec codec() {
    return Objects.requireNonNull(json, "Configure a JsonCodec");
  }

  public Request request(String method, String path) {
    return new Request(this, method, path, false);
  }

  public Request get(String path) {
    return request("GET", path);
  }

  public Request head(String path) {
    return request("HEAD", path);
  }

  public Request post(String path) {
    return request("POST", path);
  }

  public Request put(String path) {
    return request("PUT", path);
  }

  public Request patch(String path) {
    return request("PATCH", path);
  }

  public Request delete(String path) {
    return request("DELETE", path);
  }

  public void authenticate() {
    authenticate(false);
  }

  public void refresh() {
    authenticate(true);
  }

  private void authenticate(boolean force) {
    Budget b = new Budget(total, () -> {});
    ensureOpen(b);
    if (session.provider != null) session.get(b, context(b), force ? session.current() : null);
  }

  public void invalidateToken() {
    session.invalidate(false);
  }

  private void ensureOpen(Budget b) {
    if (lease.closed.get()) throw b.fail(CLOSED, 0, null);
    b.remaining();
  }

  public void close() {
    session.invalidate(true);
    try {
      lease.close();
    } catch (IOException e) {
      throw new ApiException(TRANSPORT, "close", 0, e);
    }
  }

  private AuthenticationProvider.Context context(Budget b) {
    return new AuthenticationProvider.Context() {
      private int status;

      public ApiException rejectedLogin() {
        return b.fail(AUTH, status, null);
      }

      public Instant now() {
        return clock.instant();
      }

      public Object exchange(LoginRequest input) {
        Request req = new Request(ApiClient.this, input.method, input.path, true);
        req.headers.putAll(input.headers);
        if (input.json != null) req.json(input.json);
        if (input.form != null) req.form(input.form);
        try (Response r = send(req, b, null)) {
          status = r.status;
          if (!r.successful()) throw b.fail(AUTH, r.status, null);
          return parse(read(r, b), b, r.status);
        } catch (IOException e) {
          throw b.fail(ApiException.classify(e), 0, e);
        }
      }
    };
  }

  private Response send(Request req, Budget b, Session.Snapshot snapshot) {
    ensureOpen(b);
    Headers all = new Headers();
    all.putAll(req.headers);
    all.put("X-Request-ID", b.id);
    if (snapshot != null) all.putAll(snapshot.token.headers);
    URI uri = req.uri();
    Response result = null;
    long started = System.nanoTime();
    before.accept(new ExchangeEvent(b, req, 0, 0, 0, started, null));
    try (InputStream input = req.body == null ? null : req.body.source.open()) {
      Transfer upload =
          input == null ? null : new Transfer(input, b, req.uploadProgress, req.body.length);
      WireRequest wire =
          new WireRequest(
              req.method,
              uri,
              all,
              upload,
              req.body == null ? 0 : req.body.length,
              connect,
              req.read,
              pool,
              b.remaining());
      result = Objects.requireNonNull(lease.transport.execute(wire));
      ensureOpen(b);
      Transfer download = new Transfer(result.body, b, req.progress, Transfer.length(result));
      int status = result.status;
      return new Response(
          status,
          result.headers,
          download,
          () ->
              notifyAfter(
                  new ExchangeEvent(
                      b,
                      req,
                      status,
                      upload == null ? 0 : upload.count,
                      download.count,
                      started,
                      null)));
    } catch (InterruptedException e) {
      notifyAfter(new ExchangeEvent(b, req, 0, 0, 0, started, CANCELLED));
      throw b.interrupted(e);
    } catch (IOException e) {
      abort(result, e);
      notifyAfter(new ExchangeEvent(b, req, 0, 0, 0, started, ApiException.classify(e)));
      throw b.fail(ApiException.classify(e), 0, e);
    } catch (RuntimeException | Error e) {
      abort(result, e);
      throw e;
    }
  }

  private void notifyAfter(ExchangeEvent event) {
    try {
      after.accept(event);
    } catch (RuntimeException ignored) {
      /* diagnostics must not turn a completed write into a failure */
    }
  }

  private static void abort(Response r, Throwable cause) {
    if (r != null)
      try {
        r.close();
      } catch (IOException close) {
        cause.addSuppressed(close);
      }
  }

  Response open(Request req, Budget b) {
    ensureOpen(b);
    req.uri();
    boolean auth = !req.anonymous && session.provider != null;
    Session.Snapshot token = auth ? session.get(b, context(b), null) : null;
    boolean recovered = false;
    boolean retries = policy.attempts > 1 && req.replayable();

    for (; ; ) {
      Response r;
      try {
        r = send(req, b, token);
      } catch (ApiException e) {
        if (!retries || !policy.retry(e.kind)) throw e;
        policy.pause(++b.retries, null, clock, b, e);
        if (auth) token = session.get(b, context(b), null);
        continue;
      }
      try {
        Payload payload = new Payload(r, b);
        if (auth && session.provider.rejected(r.status, payload)) {
          r.close();
          if (recovered || !req.replayable()) {
            session.reject(token);
            throw b.fail(AUTH, r.status, null);
          }
          recovered = true;
          b.recoveries++;
          token = session.get(b, context(b), token);
          continue;
        }
        if (!r.successful()) {
          ApiException last = b.fail(HTTP, r.status, null);
          if (!retries || !policy.statuses.test(r.status)) throw last;
          r.close();
          policy.pause(++b.retries, r.header("Retry-After"), clock, b, last);
          if (auth) token = session.get(b, context(b), null);
          continue;
        }
        if (req.success != null && r.status != 204 && !req.success.test(payload.get()))
          throw b.fail(BUSINESS, r.status, null);
        if (payload.bytes != null) {
          r.close();
          return new Response(r.status, r.headers, new ByteArrayInputStream(payload.bytes), null);
        }
        return r;
      } catch (IOException e) {
        abort(r, e);
        throw b.fail(ApiException.classify(e), r.status, e);
      } catch (RuntimeException | Error e) {
        abort(r, e);
        throw e;
      }
    }
  }

  private final class Payload implements Supplier<Object> {
    private byte[] bytes;
    private Object tree;
    private final Budget budget;
    private final Response response;

    Payload(Response r, Budget budget) {
      response = r;
      this.budget = budget;
    }

    public Object get() {
      if (bytes == null) {
        bytes = read(response, budget);
        tree = parse(bytes, budget, response.status);
      }
      return tree;
    }
  }

  Object parse(byte[] bytes, Budget b, int status) {
    if (bytes.length == 0) throw b.fail(EMPTY_BODY, status, null);
    try {
      return codec().parse(bytes);
    } catch (IOException | IllegalArgumentException e) {
      throw b.fail(JSON, status, e);
    }
  }

  byte[] read(Response r, Budget b) {
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] chunk = new byte[8192];
      for (int n; (n = r.body.read(chunk)) != -1; ) {
        b.remaining();
        if (n > limit - out.size()) throw b.fail(TOO_LARGE, r.status, null);
        out.write(chunk, 0, n);
      }
      return out.toByteArray();
    } catch (IOException e) {
      throw b.fail(ApiException.classify(e), r.status, e);
    }
  }
}
