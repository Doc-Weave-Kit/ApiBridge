package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;
import static org.junit.Assert.*;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class ClientTest {
  static Response reply(int status, String body) {
    return new Response(status, Map.of(), new ByteArrayInputStream(body.getBytes()), null);
  }

  static ApiBridge.Builder client(HttpTransport transport) {
    return ApiBridge.builder()
        .baseUrl("https://api.example/")
        .borrowedTransport(transport)
        .jsonCodec(new JacksonCodec());
  }

  @Test
  public void lifecycle() {
    AtomicInteger logins = new AtomicInteger();
    AuthenticationProvider provider =
        Login.login("/login")
            .credentialsHeaders("name", "pass", () -> Credentials.credentials("n", "p"))
            .tokenPath("data[0]")
            .tokenHeader("X-Key")
            .build();
    try (ApiClient c =
        client(
                r -> {
                  if (r.uri.getPath().equals("/login")) {
                    assertNull(r.body);
                    assertEquals("p", r.headers.get("pass"));
                    assertNull(r.headers.get("Business"));
                    return reply(200, "{\"data\":[\"t" + logins.incrementAndGet() + "\"]}");
                  }
                  assertFalse(r.headers.containsKey("pass"));
                  return reply(200, r.headers.getOrDefault("X-Key", "anonymous"));
                })
            .header("Business", "q")
            .auth(provider)
            .build()) {
      assertEquals("anonymous", c.get("/").unauthenticated().asString());
      assertEquals(0, logins.get());
      c.authenticate();
      assertEquals("t1", c.get("/").asString());
      c.refresh();
      assertEquals("t2", c.get("/").asString());
      c.invalidateToken();
      assertEquals("t3", c.get("/").asString());
    }
  }
 @Test public void uriAndBody(){
 try(ApiClient c=client(r->{
 assertEquals("/x/a%2Fb?x=a%20b&x=%2B",r.uri.getRawPath()+"?"+r.uri.getRawQuery());
 assertEquals("a=b%20c",new String(r.body.readAllBytes()));return reply(204,"");
 }).build()){
 c.patch("/x/{id}").path("id","a/b").queryValues("x",Arrays.asList("a b",null,"+")).form(Map.of("a","b c")).asVoid();
 for(String url:List.of("//other","http://api.example","https://api.example@evil.com","https://api.example:444"))
 assertThrows(IllegalArgumentException.class,()->c.get(url).asVoid());
 }
 }
}
