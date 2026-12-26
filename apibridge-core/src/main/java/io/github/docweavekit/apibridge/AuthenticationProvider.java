package io.github.docweavekit.apibridge;

import java.time.*;
import java.util.function.Supplier;

@FunctionalInterface
public interface AuthenticationProvider {
  default AuthenticationProvider withStore(TokenStore store) {
    AuthenticationProvider source = this;
    return new AuthenticationProvider() {
      public Token authenticate(Context context, Token old) {
        return store.acquire(context.now(), old, () -> source.authenticate(context, old));
      }

      public boolean rejected(int status, Supplier<Object> json) {
        return source.rejected(status, json);
      }
    };
  }

  Token authenticate(Context context, Token previous);

  default boolean rejected(int status, Supplier<Object> json) {
    return status == 401;
  }

  interface Context {
    Object exchange(LoginRequest request);

    Instant now();

    default ApiException rejectedLogin() {
      return new ApiException(ApiException.Kind.AUTH, "login", 200, null);
    }
  }

  static AuthenticationProvider fixed(String name, String value) {
    Token token = Token.header(name, value);
    return new AuthenticationProvider() {
      public Token authenticate(Context context, Token old) {
        return token;
      }

      public boolean rejected(int status, Supplier<Object> json) {
        return false;
      }
    };
  }

  static AuthenticationProvider bearer(String value) {
    return fixed("Authorization", Token.format("Bearer %s", value));
  }

  static AuthenticationProvider basic(String username, String password) {
    return fixed("Authorization", Credentials.credentials(username, password).basic());
  }
}
