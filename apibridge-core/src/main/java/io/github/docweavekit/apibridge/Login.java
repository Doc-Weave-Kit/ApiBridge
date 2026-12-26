package io.github.docweavekit.apibridge;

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

  public AuthenticationProvider build() {
    List<Consumer<LoginRequest>> actions = new ArrayList<>(setup);
    Headers mapped = new Headers();
    mapped.putAll(formats);
    if (mapped.isEmpty()) throw new IllegalArgumentException("Missing token header");
    Function<Object, String> reader =
        Objects.requireNonNull(extract, "tokenPath or extractor required");
    return (context, old) -> {
      LoginRequest request = new LoginRequest(path);
      actions.forEach(a -> a.accept(request));
      Object json = context.exchange(request);
      String token = reader.apply(json);
      Headers headers = new Headers();
      mapped.forEach((name, format) -> headers.put(name, Token.format(format, token)));
      return new Token(headers, null, null);
    };
  }
}
