package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.io.*;
import java.lang.reflect.Type;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.*;

/** Mutable, confined to one caller. Create a fresh request for each operation. */
public final class Request {
  final ApiClient client;
  final boolean login;
  final String method;
  String path, extract;
  final Headers headers = new Headers();
  final List<String> query = new ArrayList<>();
  Body body;
  int total, read;
  boolean anonymous, replay;
  Predicate<Object> success;
  CancellationCheck cancellation = () -> {};

  Request(ApiClient client, String method, String path, boolean login) {
    this.client = client;
    this.login = login;
    this.path = Objects.requireNonNull(path);
    this.method = method;
    if (!Arrays.asList("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS").contains(method))
      throw new IllegalArgumentException("Unsupported method");
    total = client.total;
    read = client.read;
    if (!login) {
      headers.putAll(client.headers);
      success = client.success;
      extract = client.extract;
    }
  }

  public Request path(String name, Object value) {
    String encoded = Origin.encode(value);
    if (encoded.equals(".") || encoded.equals(".."))
      throw new IllegalArgumentException("Dot segment");
    path = path.replace("{" + name + "}", encoded);
    return this;
  }

  public Request query(String name, Object value) {
    if (value != null) query.add(Origin.encode(name) + "=" + Origin.encode(value));
    return this;
  }

  public Request queryValues(String name, Iterable<?> values) {
    values.forEach(v -> query(name, v));
    return this;
  }

  URI uri() {
    return client.origin.resolve(
        path + (query.isEmpty() ? "" : (path.contains("?") ? "&" : "?") + String.join("&", query)));
  }

  public Request header(String name, String value) {
    headers.put(name, value);
    return this;
  }

  public Request accept(String type) {
    return header("Accept", type);
  }

  public Request contentType(String type) {
    return header("Content-Type", type);
  }

  public Request json(Object value) {
    try {
      body = Body.bytes(client.codec().encode(value));
      return contentType("application/json");
    } catch (IOException e) {
      throw new ApiException(JSON, "encode", 0, e);
    }
  }

  public Request form(Map<String, ?> values) {
    StringJoiner form = new StringJoiner("&");
    values.forEach(
        (k, v) -> {
          if (v != null) form.add(Origin.encode(k) + "=" + Origin.encode(v));
        });
    return text(form.toString()).contentType("application/x-www-form-urlencoded");
  }

  public Request bytes(byte[] bytes) {
    body = Body.bytes(bytes.clone());
    return this;
  }

  public Request text(String text) {
    body = Body.bytes(text.getBytes(StandardCharsets.UTF_8));
    return contentType("text/plain; charset=UTF-8");
  }

  public Request stream(InputStream stream) {
    body = Body.once(Objects.requireNonNull(stream));
    return this;
  }

  public Request timeout(Duration duration) {
    total = ApiBridge.millis(duration);
    return this;
  }

  public Request readTimeout(Duration duration) {
    read = ApiBridge.millis(duration);
    return this;
  }

  public Request cancellation(CancellationCheck check) {
    cancellation = Objects.requireNonNull(check);
    return this;
  }

  public Request unauthenticated() {
    anonymous = true;
    return this;
  }

  public Request allowReplay() {
    replay = true;
    return this;
  }

  boolean replayable() {
    return (body == null || body.repeatable)
        && (replay || Arrays.asList("GET", "HEAD", "OPTIONS", "PUT", "DELETE").contains(method));
  }

  public Request success(Predicate<Object> predicate) {
    success = predicate;
    return this;
  }

  public Request extract(String path) {
    extract = path;
    return this;
  }

  public Pages paginate(PaginationStrategy strategy) {
    return new Pages(this, strategy);
  }

  public Response open() {
    return client.open(this, new Budget(total, cancellation));
  }

  private <T> T consume(BiFunction<Response, Budget, T> consumer) {
    Budget b = new Budget(total, cancellation);
    try (Response r = client.open(this, b)) {
      T result = consumer.apply(r, b);
      b.remaining();
      return result;
    } catch (IOException e) {
      throw b.fail(ApiException.classify(e), 0, e);
    }
  }

  public byte[] asBytes() {
    return consume((r, b) -> client.read(r, b));
  }

  public String asString() {
    return new String(asBytes(), StandardCharsets.UTF_8);
  }

  public void asVoid() {
    consume((r, b) -> null);
  }

  public <T> T as(Class<T> type) {
    return decode(type);
  }

  public <T> T as(TypeRef<T> type) {
    return decode(type.type);
  }

  public <T> List<T> asList(Class<T> type) {
    return decode(TypeRef.list(type));
  }

  public Map<String, Object> asMap() {
    return as(new TypeRef<Map<String, Object>>() {});
  }

  private <T> T decode(Type type) {
    return consume(
        (r, b) -> {
          if (r.status == 204) return null;
          Object tree = client.parse(client.read(r, b), b, r.status);
          try {
            if (extract != null) tree = JsonPath.get(tree, extract);
            return tree == null ? null : client.codec().convert(tree, type);
          } catch (NoSuchElementException e) {
            throw b.fail(MISSING_PATH, r.status, e);
          } catch (IOException | IllegalArgumentException e) {
            throw b.fail(JSON, r.status, e);
          }
        });
  }

  Progress progress, uploadProgress;

  public Request onProgress(Progress callback) {
    progress = callback;
    return this;
  }

  public Request onUploadProgress(Progress callback) {
    uploadProgress = callback;
    return this;
  }

  public Request file(Path path) throws IOException {
    body = new Body(() -> Files.newInputStream(path), Files.size(path), true);
    return this;
  }

  public Request multipart(Multipart multipart) {
    body = multipart.body();
    return contentType(multipart.contentType());
  }

  public InputStream inputStream() {
    return open().body;
  }

  public Download download() {
    return new Download(this, null);
  }

  public long downloadTo(OutputStream out) throws IOException {
    long count = 0;
    try (Response response = open()) {
      byte[] bytes = new byte[32768];
      for (int n; (n = response.body.read(bytes)) != -1; ) {
        out.write(bytes, 0, n);
        count += n;
      }
    }
    return count;
  }

  public long downloadTo(Path path) throws IOException {
    Path dest = path.toAbsolutePath();
    Path temp = Files.createTempFile(dest.getParent(), ".apibridge-", ".part");
    try {
      long count;
      try (OutputStream out = Files.newOutputStream(temp)) {
        count = downloadTo(out);
      }
      try {
        Files.move(temp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException unsupported) {
        Files.move(temp, dest, StandardCopyOption.REPLACE_EXISTING);
      }
      return count;
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  public <T> void forEachJson(Class<T> type, Consumer<T> consumer) {
    consume(
        (r, b) -> {
          try {
            client
                .codec()
                .array(
                    r.body,
                    type,
                    item -> {
                      b.remaining();
                      consumer.accept(item);
                    });
          } catch (IOException e) {
            throw b.fail(JSON, r.status, e);
          }
          return null;
        });
  }
}
