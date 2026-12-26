package io.github.docweavekit.apibridge;

import java.net.*;
import java.util.*;

final class Origin {
  final URI base;

  Origin(String url, boolean allowHttp) {
    base = URI.create(url);
    if (base.getHost() == null
        || base.getRawUserInfo() != null
        || base.getRawQuery() != null
        || base.getRawFragment() != null
        || !("https".equalsIgnoreCase(base.getScheme())
            || allowHttp && "http".equalsIgnoreCase(base.getScheme())))
      throw new IllegalArgumentException(
          "Expected HTTPS base URL without credentials, query or fragment");
  }

  URI resolve(String path) {
    if (path.startsWith("//") || path.indexOf('\\') >= 0)
      throw new IllegalArgumentException("Unsafe path");
    URI uri = base.resolve(path);
    if (!base.getScheme().equalsIgnoreCase(uri.getScheme())
        || !base.getHost().equalsIgnoreCase(uri.getHost())
        || port(base) != port(uri)
        || uri.getRawUserInfo() != null
        || uri.getRawFragment() != null)
      throw new IllegalArgumentException("Invalid origin or fragment");
    return uri;
  }

  private static int port(URI uri) {
    return uri.getPort() >= 0
        ? uri.getPort()
        : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
  }

  static String encode(Object value) {
    try {
      return URLEncoder.encode(Objects.requireNonNull(value).toString(), "UTF-8")
          .replace("+", "%20")
          .replace("*", "%2A")
          .replace("%7E", "~");
    } catch (java.io.UnsupportedEncodingException e) {
      throw new AssertionError(e);
    }
  }
}
