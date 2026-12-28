package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;

import io.github.docweavekit.apibridge.CancellationCheck;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

final class JdkCodec implements ArchiveCodec {
  public Set<ArchiveFormat> formats() {
    return EnumSet.of(ZIP, GZIP);
  }

  public void read(
      ArchiveFormat format,
      Path path,
      String name,
      Charset charset,
      ExtractLimits limits,
      CancellationCheck check,
      Sink sink)
      throws IOException {
    try (InputStream raw = new BufferedInputStream(Files.newInputStream(path))) {
      if (format == GZIP) {
        try (GZIPInputStream in = new GZIPInputStream(raw, 32768)) {
          sink.entry(Formats.singleName(name, format), false, -1, Files.size(path), in);
        }
      } else {
        ZipIndex index = ZipIndex.read(path, charset, limits, check);
        try (ZipInputStream in = new ZipInputStream(raw, charset)) {
          for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
            check.check();
            sink.entry(e.getName(), e.isDirectory(), e.getSize(), e.getCompressedSize(), in);
            index.consume(e);
          }
          index.finish();
        }
      }
    }
  }
}
