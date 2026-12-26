package io.github.docweavekit.apibridge;

import java.util.*;

@FunctionalInterface
public interface PaginationStrategy {
  /**
   * Return the following page or null to stop. The input is a fresh copy of the original request.
   */
  Request page(Request base, long page, long received, Object previous);

  static PaginationStrategy pageNumber(String param, long first) {
    return (r, i, n, p) -> r.query(param, Math.addExact(first, i));
  }

  static PaginationStrategy offset(String param, long first) {
    return (r, i, n, p) -> r.query(param, Math.addExact(first, n));
  }

  static PaginationStrategy cursor(String param, String nextPath) {
    return (r, i, n, p) -> {
      if (i == 0) return r;
      Object next = next(p, nextPath);
      return next == null ? null : r.query(param, next);
    };
  }

  static PaginationStrategy nextUrl(String nextPath) {
    return (r, i, n, p) -> {
      if (i == 0) return r;
      Object next = next(p, nextPath);
      if (next == null) return null;
      r.path = r.client.origin.resolve(next.toString()).toASCIIString();
      r.query.clear();
      return r;
    };
  }

  static Object next(Object json, String path) {
    try {
      Object v = JsonPath.get(json, path);
      return "".equals(v) ? null : v;
    } catch (NoSuchElementException e) {
      return null;
    }
  }
}
