package io.github.docweavekit.apibridge;

import java.util.*;

final class Headers extends TreeMap<String, String> {
  Headers() {
    super(String.CASE_INSENSITIVE_ORDER);
  }

  static String validName(String name) {
    if (!name.matches("[A-Za-z0-9!#$%&'*+.^_`|~-]+")
        || Arrays.asList(
                "host",
                "content-length",
                "connection",
                "transfer-encoding",
                "upgrade",
                "expect",
                "proxy-authorization")
            .contains(name.toLowerCase(Locale.ROOT)))
      throw new IllegalArgumentException("Invalid or reserved header name");
    return name;
  }

  static String validValue(String v) {
    if (v == null || v.chars().anyMatch(c -> c < 32 || c > 126))
      throw new IllegalArgumentException("Invalid header value");
    return v;
  }

  @Override
  public String put(String key, String value) {
    return super.put(validName(key), validValue(value));
  }

  @Override
  public void putAll(Map<? extends String, ? extends String> other) {
    other.forEach(this::put);
  }
}
