package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.Credentials.credentials;
import static io.github.docweavekit.apibridge.Login.login;
import static org.junit.Assert.*;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.Test;

/**
 * Run with mvn -pl apibridge-jdk11 -am -Dtest=QuickstartTest
 * -Dsurefire.failIfNoSpecifiedTests=false test
 */
public class QuickstartTest {
  public static void main(String[] args) throws Exception {
    new QuickstartTest().headersAndJson();
  }

  @Test
  public void headersAndJson() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/login",
        e -> {
          HeadersCheck check = new HeadersCheck(e);
          if (!check.has("username", "demo") || !check.has("password", "example"))
            send(e, 401, "{}");
          else send(e, 200, "{\"data\":{\"token\":\"sample\"}}");
        });
    server.createContext(
        "/users/1001",
        e -> {
          HeadersCheck check = new HeadersCheck(e);
          if (!check.has("Authorization", "Bearer sample")
              || e.getRequestHeaders().containsKey("password")) send(e, 401, "{}");
          else send(e, 200, "{\"data\":{\"name\":\"Chris\"}}");
        });
    server.start();
    try (ApiClient client =
        ApiBridge.builder()
            .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
            .allowPlainHttp() // local fixture with synthetic credentials only
            .transport(JdkTransport.factory())
            .jsonCodec(new JacksonCodec())
            .auth(
                login("/login")
                    .credentialsHeaders(
                        "username", "password", () -> credentials("demo", "example"))
                    .tokenPath("data.token")
                    .tokenHeader("Authorization", "Bearer %s")
                    .build())
            .build()) {
      Map<String, Object> user = client.get("/users/{id}").path("id", 1001).extract("data").asMap();
      assertEquals("Chris", user.get("name"));
      System.out.println(user.get("name"));
    } finally {
      server.stop(0);
    }
  }

  private static class HeadersCheck {
    private final HttpExchange exchange;

    HeadersCheck(HttpExchange exchange) {
      this.exchange = exchange;
    }

    boolean has(String name, String value) {
      return value.equals(exchange.getRequestHeaders().getFirst(name));
    }
  }

  private static void send(HttpExchange e, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    e.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = e.getResponseBody()) {
      out.write(bytes);
    }
  }
}
