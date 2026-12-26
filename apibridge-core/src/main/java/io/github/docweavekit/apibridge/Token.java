package io.github.docweavekit.apibridge;

import java.time.*;
import java.util.*;

/** Opaque session material. Never log accessors. */
public final class Token {
  final Map<String, String> headers;
  final Instant expiry;
  private final String refresh;

  public Token(Map<String, String> headers, Instant expiry, String refresh) {
    Headers copy = new Headers();
    copy.putAll(headers);
    if (copy.isEmpty() || copy.values().stream().anyMatch(v -> v.trim().isEmpty()))
      throw new IllegalArgumentException("Empty authentication header");
    this.headers = Collections.unmodifiableMap(copy);
    this.expiry = expiry;
    this.refresh = refresh;
  }

  public Instant expiresAt() {
    return expiry;
  }

  public Map<String, String> headers() {
    return headers;
  }

  public String refreshToken() {
    return refresh;
  }

  public static Token header(String name, String value) {
    return new Token(Collections.singletonMap(name, value), null, null);
  }

  static String format(String pattern, String value) {
    if (pattern.indexOf("%s") < 0
        || pattern.replaceFirst("%s", "").contains("%")
        || value == null
        || value.trim().isEmpty())
      throw new IllegalArgumentException("Expected one %s and a nonempty token");
    return Headers.validValue(pattern.replace("%s", Headers.validValue(value)));
  }
}
