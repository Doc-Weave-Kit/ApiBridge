package io.github.docweavekit.apibridge;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Each file is opened only when its part is reached. */
public final class Multipart {
  private final String boundary = "bridge-" + UUID.randomUUID();
  private final List<Body.Source> sources = new ArrayList<>();

  public static Multipart multipart() {
    return new Multipart();
  }

  private String quoted(String s) {
    if (!Headers.validValue(s).matches("[^\\\"\\\\]+"))
      throw new IllegalArgumentException("Invalid part name");
    return "\"" + s + "\"";
  }

  private void text(String value) {
    byte[] bytes = value.getBytes(UTF_8);
    sources.add(() -> new ByteArrayInputStream(bytes));
  }

  private String prefix(String name) {
    return "--" + boundary + "\r\nContent-Disposition: form-data; name=" + quoted(name);
  }

  public Multipart field(String name, String value) {
    text(prefix(name) + "\r\n\r\n" + value + "\r\n");
    return this;
  }

  public Multipart file(String name, Path path, String type) {
    text(
        prefix(name)
            + "; filename="
            + quoted(path.getFileName().toString())
            + "\r\nContent-Type: "
            + Headers.validValue(type)
            + "\r\n\r\n");
    sources.add(() -> Files.newInputStream(path));
    text("\r\n");
    return this;
  }

  String contentType() {
    return "multipart/form-data; boundary=" + boundary;
  }

  Body body() {
    List<Body.Source> parts = new ArrayList<>(sources);
    parts.add(() -> new ByteArrayInputStream(("--" + boundary + "--\r\n").getBytes(UTF_8)));
    return new Body(
        () ->
            new InputStream() {
              final Iterator<Body.Source> it = parts.iterator();
              InputStream part;
              boolean closed;

              public int read() throws IOException {
                byte[] b = new byte[1];
                return read(b, 0, 1) < 0 ? -1 : b[0] & 255;
              }

              public int read(byte[] bytes, int offset, int len) throws IOException {
                if (closed) throw new IOException("Closed");
                while (true) {
                  if (part == null) {
                    if (!it.hasNext()) return -1;
                    part = it.next().open();
                  }
                  int n = part.read(bytes, offset, len);
                  if (n >= 0) return n;
                  part.close();
                  part = null;
                }
              }

              public void close() throws IOException {
                closed = true;
                if (part != null) part.close();
              }
            },
        -1,
        true);
  }
}
