package io.github.docweavekit.apibridge;

import java.util.*;
import java.util.regex.*;

/** Dotted names with nonnegative list subscripts. No expression evaluation. */
public final class JsonPath {
  private JsonPath() {}

  private static final Pattern PART = Pattern.compile("(?:^|\\.)([a-zA-Z0-9_-]+)|\\[([0-9]+)\\]");

  public static Object get(Object root, String path) {
    Matcher m = PART.matcher(path);
    int pos = 0;
    if (path.isEmpty() || path.startsWith(".")) throw new IllegalArgumentException("Invalid path");
    while (m.find()) {
      if (pos != m.start()) throw new IllegalArgumentException("Invalid path");
      pos = m.end();
      if (m.group(1) != null) {
        if (!(root instanceof Map) || !((Map<?, ?>) root).containsKey(m.group(1)))
          throw new NoSuchElementException("Missing field");
        root = ((Map<?, ?>) root).get(m.group(1));
      } else {
        int i = Integer.parseInt(m.group(2));
        if (!(root instanceof List) || i >= ((List<?>) root).size())
          throw new NoSuchElementException("Missing index");
        root = ((List<?>) root).get(i);
      }
    }
    if (pos != path.length()) throw new IllegalArgumentException("Invalid path");
    return root;
  }
}
