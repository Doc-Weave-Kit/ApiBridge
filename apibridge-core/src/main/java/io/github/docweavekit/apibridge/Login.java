package io.github.docweavekit.apibridge;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.*;

/** Build an immutable provider. Suppliers are invoked on the login leader only. */
public final class Login {
  private final String path;
  private final List<Consumer<LoginRequest>> setup = new ArrayList<>();
  private Function<Object, String> extract;
  private final Headers formats = new Headers();

  private Login(String path) {
    this.path = Objects.requireNonNull(path);
  }

  public static Login login(String path) {
    return new Login(path);
  }

  public Login tokenPath(String path) {
    return tokenExtractor(json -> text(json, path));
  }

  private static String text(Object json, String path) {
    Object v = JsonPath.get(json, path);
    if (!(v instanceof String) || ((String) v).trim().isEmpty())
      throw new IllegalArgumentException("Expected nonempty token string");
    return (String) v;
  }

  public Login tokenExtractor(Function<Object, String> fn) {
    extract = Objects.requireNonNull(fn);
    return this;
  }

  public Login tokenHeader(String name) {
    return tokenHeader(name, "%s");
  }

  public Login tokenHeader(String name, String pattern) {
    Token.format(pattern, "test");
    formats.put(name, pattern);
    return this;
  }

  public Login configure(Consumer<LoginRequest> customize) {
    setup.add(customize);
    return this;
  }

  public Login method(String method) {
    return configure(r -> r.method(method));
  }

  public Login header(String key, String value) {
    return header(key, () -> value);
  }

  public Login header(String key, Supplier<String> value) {
    return configure(r -> r.header(key, value.get()));
  }

  public Login headers(Supplier<Map<String, String>> headers) {
    return configure(r -> headers.get().forEach(r::header));
  }

  public Login credentialsHeaders(
      String username, String password, Supplier<Credentials> supplier) {
    if (username.equalsIgnoreCase(password))
      throw new IllegalArgumentException("Duplicate credential names");
    return configure(
        r -> {
          Credentials c = supplier.get();
          r.header(username, c.user).header(password, c.password);
        });
  }

  public Login basic(Supplier<Credentials> credentials) {
    return header("Authorization", () -> credentials.get().basic());
  }

  public Login json(Supplier<?> body) {
    return configure(r -> r.json(body.get()));
  }

  public Login form(Supplier<Map<String, ?>> body) {
    return configure(r -> r.form(body.get()));
  }

  private BiFunction<Object, Instant, Instant> expiry = (json, now) -> null;
  private Predicate<Object> success = json -> true;
  private BiPredicate<Integer, Supplier<Object>> rejection = (status, json) -> status == 401;
  private String refreshPath;
  private Function<String, LoginRequest> refresh;
  private boolean fallback;

  public Login expiresInPath(String path) {
    return expiresInPath(path, ChronoUnit.SECONDS);
  }

  public Login expiresInPath(String path, ChronoUnit unit) {
    expiry =
        (json, now) -> now.plus(Long.parseLong(String.valueOf(JsonPath.get(json, path))), unit);
    return this;
  }

  public Login expiresAtPath(String path, Function<String, Instant> parser) {
    expiry = (json, now) -> parser.apply(text(json, path));
    return this;
  }

  public Login ttl(Duration ttl) {
    expiry = (json, now) -> now.plus(ttl);
    return this;
  }

  public Login success(Predicate<Object> predicate) {
    success = Objects.requireNonNull(predicate);
    return this;
  }

  public Login rejected(BiPredicate<Integer, Supplier<Object>> predicate) {
    rejection = Objects.requireNonNull(predicate);
    return this;
  }

  public Login refresh(
      String tokenPath, Function<String, LoginRequest> request, boolean fallbackToLogin) {
    refreshPath = Objects.requireNonNull(tokenPath);
    refresh = Objects.requireNonNull(request);
    fallback = fallbackToLogin;
    return this;
  }

  public AuthenticationProvider build() {
    List<Consumer<LoginRequest>> actions = new ArrayList<>(setup);
    Headers mapped = new Headers();
    mapped.putAll(formats);
    if (mapped.isEmpty()) throw new IllegalArgumentException("Missing token header");
    Function<Object, String> reader =
        Objects.requireNonNull(extract, "tokenPath or extractor required");
    BiFunction<Object, Instant, Instant> expires = expiry;
    Predicate<Object> accepted = success;
    BiPredicate<Integer, Supplier<Object>> rejected = rejection;
    Function<String, LoginRequest> renew = refresh;
    String key = refreshPath, endpoint = path;
    boolean allowFallback = fallback;
    return new AuthenticationProvider() {
      public boolean rejected(int status, Supplier<Object> json) {
        return rejected.test(status, json);
      }

      public Token authenticate(Context context, Token old) {
        if (renew != null && old != null && old.refreshToken() != null) {
          try {
            return read(context, renew.apply(old.refreshToken()), old.refreshToken());
          } catch (ApiException ex) {
            if (!allowFallback
                || ex.kind != ApiException.Kind.AUTH
                || !(ex.status == 400
                    || ex.status == 401
                    || ex.status == 403
                    || ex.status / 100 == 2)) throw ex;
          }
        }
        LoginRequest request = new LoginRequest(endpoint);
        actions.forEach(a -> a.accept(request));
        return read(context, request, null);
      }

      private Token read(Context context, LoginRequest request, String previous) {
        Object json = context.exchange(request);
        if (!accepted.test(json))
          throw new ApiException(ApiException.Kind.AUTH, "login", 200, null);
        String token = reader.apply(json);
        Headers headers = new Headers();
        mapped.forEach((name, format) -> headers.put(name, Token.format(format, token)));
        String next = previous;
        if (key != null)
          try {
            next = text(json, key);
          } catch (NoSuchElementException e) {
            if (previous == null) throw e;
          }
        return new Token(headers, expires.apply(json, context.now()), next);
      }
    };
  }
}
