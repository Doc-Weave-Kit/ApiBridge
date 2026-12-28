package io.github.docweavekit.apibridge.archive.commons;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;

import io.github.docweavekit.apibridge.archive.*;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.compress.MemoryLimitException;
import org.apache.commons.compress.PasswordRequiredException;
import org.apache.commons.compress.archivers.sevenz.*;
import org.apache.commons.compress.archivers.tar.*;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

/** Optional service provider. Does not publish, delete or choose output paths. */
public final class CommonsCodec implements ArchiveCodec {
  public Set<ArchiveFormat> formats() {
    return EnumSet.of(TAR, XZ, BZIP2, SEVEN_Z);
  }

  public void read(
      ArchiveFormat format,
      Path file,
      String name,
      Charset charset,
      ExtractLimits limits,
      SecurityCheck check,
      Sink sink)
      throws IOException {
    try {
      if (format == SEVEN_Z) {
        seven(file, limits, check, sink);
        return;
      }
      try (BufferedInputStream raw = new BufferedInputStream(Files.newInputStream(file))) {
        if (format == TAR) {
          if (Files.size(file) < 1024 || Files.size(file) % 512 != 0)
            throw new ArchiveException(CORRUPT, "TAR size");
          try (CheckedTar tar = new CheckedTar(raw, limits, check)) {
            for (TarArchiveEntry e; (e = tar.getNextEntry()) != null; ) {
              check.check();
              if (e.isSparse()
                  || e.isLink()
                  || e.isSymbolicLink()
                  || !e.isDirectory() && !e.isFile())
                throw new ArchiveException(UNSAFE, "Special TAR entry");
              sink.entry(e.getName(), e.isDirectory(), e.getSize(), -1, tar);
            }
          }
        } else {
          try (InputStream in =
              format == XZ
                  ? XZCompressorInputStream.builder()
                      .setInputStream(raw)
                      .setDecompressConcatenated(true)
                      .setMemoryLimitKiB(limits.maxDecoderMemoryKiB)
                      .get()
                  : new BZip2CompressorInputStream(raw, true)) {
            sink.entry(format.outputName(name), false, -1, Files.size(file), in);
          }
        }
      }
    } catch (MemoryLimitException e) {
      throw error(LIMIT, "Decoder memory limit", e);
    } catch (PasswordRequiredException e) {
      throw error(UNSUPPORTED, "Encrypted archive", e);
    }
  }

  private static ArchiveException error(
      ArchiveException.Kind kind, String message, Exception cause) {
    ArchiveException ex = new ArchiveException(kind, message, cause);
    return ex;
  }

  private void seven(Path file, ExtractLimits limits, SecurityCheck check, Sink sink)
      throws IOException {
    try (SevenZFile z =
        SevenZFile.builder().setPath(file).setMaxMemoryLimitKiB(limits.maxDecoderMemoryKiB).get()) {
      InputStream in =
          new InputStream() {
            public int read() throws IOException {
              return z.read();
            }

            public int read(byte[] b, int off, int len) throws IOException {
              return z.read(b, off, len);
            }
          };
      for (SevenZArchiveEntry e; (e = z.getNextEntry()) != null; ) {
        check.check();
        int attr = e.getHasWindowsAttributes() ? e.getWindowsAttributes() : 0;
        int kind = (attr >>> 16) & 0170000;
        if (e.isAntiItem()
            || (attr & 0x400) != 0
            || (kind != 0 && kind != 0100000 && kind != 0040000))
          throw new ArchiveException(UNSAFE, "7Z special entry");
        if (e.getName() == null) throw new ArchiveException(UNSUPPORTED, "Unnamed 7Z entry");
        sink.entry(
            e.getName(),
            e.isDirectory(),
            e.getSize(),
            -1,
            e.hasStream() ? in : new ByteArrayInputStream(new byte[0]));
      }
    }
  }
}
