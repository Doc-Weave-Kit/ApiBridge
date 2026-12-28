package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/**
 * Bounded central-directory preflight. ZipInputStream alone ignores missing central records and
 * does not expose Unix mode bits. Payloads are always decoded by the JDK.
 */
final class ZipIndex {
  private static final class Entry {
    final long crc, size, compressed;

    Entry(byte[] header) {
      crc = u32(header, 16);
      size = u32(header, 24);
      compressed = u32(header, 20);
    }

    boolean matches(ZipEntry entry) {
      // For ZIP64 sentinels the JDK validates the sizes using the ZIP64 extra field.
      return crc == entry.getCrc()
          && (size == 0xffffffffL || size == entry.getSize())
          && (compressed == 0xffffffffL || compressed == entry.getCompressedSize());
    }
  }

  private final Map<String, Deque<Entry>> entries = new HashMap<>();
  boolean document;

  private static int u16(byte[] b, int n) {
    return (b[n] & 255) | ((b[n + 1] & 255) << 8);
  }

  private static long u32(byte[] b, int n) {
    return u16(b, n) | ((long) u16(b, n + 2) << 16);
  }

  private static long u64(byte[] b, int n) throws IOException {
    long value = u32(b, n) | (u32(b, n + 4) << 32);
    if (value < 0) throw new ZipException("ZIP64 value too large");
    return value;
  }

  private static void require(boolean valid) throws IOException {
    if (!valid) throw new ZipException("Invalid ZIP directory");
  }

  static ZipIndex read(
      Path path, Charset charset, ExtractLimits limits, ArchiveCodec.SecurityCheck check)
      throws IOException {
    ZipIndex index = new ZipIndex();
    try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
      long length = file.length();
      byte[] tail = new byte[(int) Math.min(length, 65557)];
      file.seek(length - tail.length);
      file.readFully(tail);
      int p = tail.length - 22;
      while (p >= 0 && (u32(tail, p) != 0x06054b50 || p + 22 + u16(tail, p + 20) != tail.length))
        p--;
      require(p >= 0);
      if (u32(tail, p + 4) != 0 || u16(tail, p + 8) != u16(tail, p + 10))
        throw new ArchiveException(UNSUPPORTED, "Multi-volume ZIP");
      long count = u16(tail, p + 10),
          size = u32(tail, p + 12),
          start = u32(tail, p + 16),
          end = length - tail.length + p;
      if (p >= 20 && u32(tail, p - 20) == 0x07064b50) {
        require(u32(tail, p - 16) == 0 && u32(tail, p - 4) == 1);
        end = u64(tail, p - 12);
        byte[] record = new byte[56];
        file.seek(end);
        file.readFully(record);
        require(
            u32(record, 0) == 0x06064b50
                && u64(record, 16) == 0
                && u64(record, 24) == u64(record, 32));
        count = u64(record, 32);
        size = u64(record, 40);
        start = u64(record, 48);
      }
      if (count > limits.maxEntries || size > limits.maxMetadataBytes)
        throw new ArchiveException(LIMIT, "ZIP metadata limit");
      require(end <= length && end - start == size);
      file.seek(start);
      byte[] header = new byte[46];
      for (long i = 0; i < count; i++) {
        check.check();
        file.readFully(header);
        require(u32(header, 0) == 0x02014b50);
        int flags = u16(header, 8), method = u16(header, 10), mode = u16(header, 40) & 0170000;
        if ((flags & 1) != 0 || (method != 0 && method != 8))
          throw new ArchiveException(UNSUPPORTED, "Encrypted or unsupported ZIP method");
        if ((mode != 0 && mode != 0100000 && mode != 0040000) || (u32(header, 38) & 0x400) != 0)
          throw new ArchiveException(UNSAFE, "ZIP link or special file");
        int len = u16(header, 28);
        if (len > 4L * limits.maxPathLength) throw new ArchiveException(LIMIT, "ZIP name length");
        byte[] bytes = new byte[len];
        file.readFully(bytes);
        String name = new String(bytes, (flags & 2048) != 0 ? StandardCharsets.UTF_8 : charset);
        if (name.equals("[Content_Types].xml")
            || name.equals("META-INF/MANIFEST.MF")
            || name.equals("META-INF/container.xml")
            || name.equals("META-INF/manifest.xml")
            || name.equals("AndroidManifest.xml")) index.document = true;
        index.entries.computeIfAbsent(name, k -> new ArrayDeque<>()).add(new Entry(header));
        file.seek(file.getFilePointer() + u16(header, 30) + u16(header, 32));
      }
      require(file.getFilePointer() == end);
    }
    return index;
  }

  void consume(ZipEntry e) throws IOException {
    Deque<Entry> list = entries.get(e.getName());
    require(list != null && list.removeFirst().matches(e));
    if (list.isEmpty()) entries.remove(e.getName());
  }

  void finish() throws IOException {
    require(entries.isEmpty());
  }
}
