package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class LoginTest {
  @Test
  public void loginOnly() {
    AtomicInteger calls = new AtomicInteger();
    Login login =
        Login.login("/login")
            .credentialsHeaders(
                "u", "p", () -> Credentials.credentials("n", "s" + calls.incrementAndGet()))
            .tokenPath("t")
            .tokenHeader("K")
            .tokenHeader("Authorization", "Bearer %s");
    AuthenticationProvider provider = login.build();
    login.header("other", "x");
    assertEquals(0, calls.get());
    Token token =
        provider.authenticate(
            new AuthenticationProvider.Context() {
              public Instant now() {
                return Instant.EPOCH;
              }

              public Object exchange(LoginRequest r) {
                assertEquals("POST", r.method);
                assertNull(r.json);
                assertNull(r.form);
                assertEquals(2, r.headers.size());
                assertEquals("s1", r.headers.get("P"));
                return Collections.singletonMap("t", "123");
              }
            },
            null);
    assertEquals(1, calls.get());
    assertEquals(2, token.headers.size());
    assertEquals("Bearer 123", token.headers.get("authorization"));
    assertFalse(token.headers.containsKey("p"));
  }
}
