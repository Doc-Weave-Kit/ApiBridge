package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;
import org.junit.*;

public class AdapterTest {
  static final List<HttpTransport.Factory> adapters =
      List.of(JdkTransport.factory(), Apache4.factory(), Apache5.factory());
  static final char[] PASS = "testpass".toCharArray();
  static Path dir;

  static void tool(String args) throws Exception {
    List<String> cmd = new ArrayList<>();
    cmd.add(Paths.get(System.getProperty("java.home"), "bin", "keytool").toString());
    cmd.addAll(Arrays.asList((args + " -storepass testpass").split(" ")));
    Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
    String text = new String(p.getInputStream().readAllBytes());
    assertEquals(text, 0, p.waitFor());
  }

  static void key(String name, String opts) throws Exception {
    tool(
        "-genkeypair -keyalg EC -keysize 256 -storetype PKCS12 -keystore "
            + name
            + ".p12 -alias "
            + name
            + " -dname CN=localhost "
            + opts);
    tool("-exportcert -rfc -alias " + name + " -keystore " + name + ".p12 -file " + name + ".pem");
  }

  @BeforeClass
  public static void prepare() throws Exception {
    String reuse = System.getProperty("test.certs");
    dir = reuse == null ? Files.createTempDirectory("api-tls") : Paths.get(reuse).toAbsolutePath();
    if (Files.exists(dir.resolve("server.cer"))) return;
    String san = "-ext SAN=ip:127.0.0.1";
    key("peer", san);
    key("expired", san + " -startdate -10d -validity 1");
    key("ca", "-ext bc:c");
    key("server", san);
    tool("-certreq -keystore server.p12 -alias server -file req");
    tool("-gencert -alias ca -keystore ca.p12 -infile req -outfile server.cer " + san);
    tool("-importcert -noprompt -keystore server.p12 -alias ca -file ca.pem");
    tool("-importcert -keystore server.p12 -alias server -file server.cer");
  }

  @AfterClass
  public static void cleanup() throws Exception {
    if (System.getProperty("test.certs") != null) return;
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
      for (Path p : entries) Files.delete(p);
    }
    Files.delete(dir);
  }

  static HttpsServer https(String name) throws Exception {
    KeyStore store = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(dir.resolve(name + ".p12"))) {
      store.load(in, PASS);
    }
    KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    km.init(store, PASS);
    SSLContext tls = SSLContext.getInstance("TLS");
    tls.init(km.getKeyManagers(), null, null);
    HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setHttpsConfigurator(new HttpsConfigurator(tls));
    server.createContext("/", e -> reply(e, 200, "ok"));
    server.start();
    return server;
  }

  static void reply(HttpExchange e, int code, String text) throws IOException {
    byte[] body = text.getBytes();
    e.sendResponseHeaders(code, body.length);
    try (OutputStream out = e.getResponseBody()) {
      out.write(body);
    }
  }

  static ApiBridge.Builder builder(HttpServer s, HttpTransport.Factory f, String host) {
    return ApiBridge.builder()
        .baseUrl(
            (s instanceof HttpsServer ? "https" : "http")
                + "://"
                + host
                + ":"
                + s.getAddress().getPort())
        .transport(f);
  }

  static void fails(ApiBridge.Builder b) {
    try (ApiClient c = b.build()) {
      ApiException error = assertThrows(ApiException.class, () -> c.get("/").asVoid());
      assertEquals(error.getCause().toString(), ApiException.Kind.TLS, error.kind);
    }
  }

  @Test
  public void certificates() throws Exception {
    for (String name : List.of("peer", "server", "expired")) {
      HttpsServer s = https(name);
      try {
        for (HttpTransport.Factory f : adapters) {
          ApiBridge.Builder b = builder(s, f, "127.0.0.1");
          fails(b);
          Path cert = dir.resolve((name.equals("server") ? "ca" : name) + ".pem");
          Tls trust = Tls.tls().trustCertificate(cert);
          if (name.equals("expired")) {
            fails(b.tls(trust));
            continue;
          }
          try (ApiClient c = b.tls(trust).build()) {
            assertEquals("ok", c.get("/").asString());
          }
          try (ApiClient c =
              b.tls(
                      Tls.tls()
                          .customOnly()
                          .trustCertificates(dir.resolve("peer.pem"), dir.resolve("ca.pem")))
                  .build()) {
            assertEquals("ok", c.get("/").asString());
          }
          fails(builder(s, f, "localhost").tls(trust));
          fails(b.tls(trust.pinSpki(Base64.getEncoder().encodeToString(new byte[32]))));
        }
      } finally {
        s.stop(0);
      }
    }
  }

  @Test
  public void http() throws Exception {
    AtomicInteger leaked = new AtomicInteger();
    HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    s.createContext(
        "/redirect",
        e -> {
          e.getResponseHeaders()
              .add("Location", "http://localhost:" + s.getAddress().getPort() + "/sink");
          reply(e, 302, "redirect");
        });
    s.createContext(
        "/sink",
        e -> {
          leaked.incrementAndGet();
          reply(e, 200, "oops");
        });
    s.createContext(
        "/login",
        e ->
            reply(
                e,
                "secret".equals(e.getRequestHeaders().getFirst("Password")) ? 200 : 400,
                "{\"token\":\"access\"}"));
    s.createContext(
        "/api",
        e ->
            reply(
                e,
                e.getRequestHeaders().getFirst("Password") == null
                        && "access".equals(e.getRequestHeaders().getFirst("Key"))
                    ? 200
                    : 401,
                new String(e.getRequestBody().readAllBytes())));
    s.start();
    try {
      for (HttpTransport.Factory f : adapters) {
        try (ApiClient c =
            builder(s, f, "127.0.0.1")
                .allowPlainHttp()
                .jsonCodec(new JacksonCodec())
                .auth(
                    Login.login("/login")
                        .header("Password", "secret")
                        .tokenPath("token")
                        .tokenHeader("Key")
                        .build())
                .build()) {
          assertEquals("payload", c.patch("/api").text("payload").asString());
          assertEquals(
              302, assertThrows(ApiException.class, () -> c.get("/redirect").asVoid()).status);
          assertEquals(0, leaked.get());
        }
      }
    } finally {
      s.stop(0);
    }
  }
}
