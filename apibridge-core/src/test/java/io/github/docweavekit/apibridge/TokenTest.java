package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class TokenTest {
  @Test
  public void paths() {
    Object root =
        Collections.singletonMap(
            "data", Arrays.asList(null, Collections.singletonMap("key", "abc")));
    assertEquals("abc", JsonPath.get(root, "data[1].key"));
    assertNull(JsonPath.get(root, "data[0]"));
    assertThrows(NoSuchElementException.class, () -> JsonPath.get(root, "data[2]"));
    assertThrows(IllegalArgumentException.class, () -> JsonPath.get(root, "data[1+1]"));
  }

  @Test
  public void headers() {
    assertEquals("Bearer x", Token.format("Bearer %s", "x"));
    for (String s : Arrays.asList("%s%s", "%d", "%%s", ""))
      assertThrows(IllegalArgumentException.class, () -> Token.format(s, "v"));
    for (String v : Arrays.asList(" ", "a\r\nb", "\0"))
      assertThrows(IllegalArgumentException.class, () -> Token.format("%s", v));
  }
}
