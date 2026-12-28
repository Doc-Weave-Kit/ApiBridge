package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;
import static org.junit.Assert.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

public class CodecTest {
  @Rule public TemporaryFolder folder = new TemporaryFolder();

  static byte[] gzip(byte[] data) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
      out.write(data);
    }
    return bytes.toByteArray();
  }

  static byte[] zip(Object... entries) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(bytes)) {
      for (int i = 0; i < entries.length; i += 2) {
        out.putNextEntry(new ZipEntry((String) entries[i]));
        out.write((byte[]) entries[i + 1]);
        out.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  private byte[] decode(byte[] input) throws Exception {
    Path p = Files.write(folder.newFile().toPath(), input);
    ArchiveFormat f = Formats.detect(p, "wrong.7z");
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    new JdkCodec()
        .read(
            f,
            p,
            "archive",
            StandardCharsets.UTF_8,
            ExtractLimits.builder().build(),
            () -> {},
            (n, d, s, c, in) -> {
              int b;
              while ((b = in.read()) != -1) data.write(b);
            });
    return data.toByteArray();
  }

  @Test
  public void jdkStreams() throws Exception {
    byte[] raw = new byte[] {1, 2, 3}, z = zip("你好", raw);
    assertArrayEquals(raw, decode(z));
    assertEquals(0, decode(zip()).length);
    assertThrows(IOException.class, () -> decode(Arrays.copyOf(z, z.length - 1)));
    ByteArrayOutputStream members = new ByteArrayOutputStream();
    members.write(gzip(raw));
    members.write(gzip(raw));
    assertEquals(6, decode(members.toByteArray()).length);
    byte[] g = gzip(raw);
    g[g.length - 8] ^= 1;
    assertThrows(IOException.class, () -> decode(g));
  }

  @Test
  public void providerIsolation() throws Exception {
    Codecs core = new Codecs(new ClassLoader(null) {}, Collections.emptyList());
    assertTrue(core.require(ZIP) instanceof JdkCodec);
    assertTrue(
        assertThrows(ArchiveException.class, () -> core.require(TAR))
            .getMessage()
            .contains("commons"));
    assertThrows(
        ArchiveException.class, () -> new Codecs(null, Collections.singletonList(new JdkCodec())));
  }
}
