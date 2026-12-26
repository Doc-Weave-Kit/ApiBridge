package io.github.docweavekit.apibridge;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class Credentials {
  final String user, password;

  private Credentials(String user, String password) {
    this.user = Objects.requireNonNull(user);
    this.password = Objects.requireNonNull(password);
  }

  public static Credentials credentials(String user, String password) {
    return new Credentials(user, password);
  }

  String basic() {
    if (user.contains(":")) throw new IllegalArgumentException("Colon in Basic username");
    return "Basic "
        + Base64.getEncoder()
            .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
  }
}
