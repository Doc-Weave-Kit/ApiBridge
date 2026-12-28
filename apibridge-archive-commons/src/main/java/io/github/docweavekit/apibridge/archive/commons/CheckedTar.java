package io.github.docweavekit.apibridge.archive.commons;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;

import io.github.docweavekit.apibridge.archive.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.compress.archivers.sevenz.*;
import org.apache.commons.compress.archivers.tar.*;

/** Reject special types and bound extension headers before Commons processes them. */
final class CheckedTar extends TarArchiveInputStream {
  private final BufferedInputStream input;
  private final ExtractLimits limits;
  private final ArchiveCodec.SecurityCheck check;
  private long metadata;
  private int extensions;

  CheckedTar(BufferedInputStream in, ExtractLimits limits, ArchiveCodec.SecurityCheck check) {
    super(in);
    this.input = in;
    this.limits = limits;
    this.check = check;
  }

  @Override
  protected byte[] readRecord() throws IOException {
    check.check();
    byte[] record = super.readRecord();
    if (record == null) throw new ArchiveException(CORRUPT, "Missing TAR end marker");
    if (isEOFRecord(record)) {
      if (extensions > 0) throw new ArchiveException(CORRUPT, "Dangling TAR extension");
      return record;
    }
    TarArchiveEntry entry = new TarArchiveEntry(record);
    if (!entry.isCheckSumOK()) throw new ArchiveException(CORRUPT, "TAR header checksum");
    switch (entry.getLinkFlag()) {
      case 0:
      case '0':
      case '5':
        extensions = 0;
        break;
      case 'x':
      case 'X':
      case 'g':
      case 'L':
        long size = entry.getSize();
        if (++extensions > 8
            || size < 0
            || size > 1048576
            || size > limits.maxMetadataBytes - metadata)
          throw new ArchiveException(LIMIT, "TAR extension limit");
        metadata += size;
        // Commons normalizes absolute long names. Inspect them before normalization.
        input.mark((int) size + 1);
        byte[] bytes = new byte[(int) size];
        new DataInputStream(input).readFully(bytes);
        input.reset();
        String raw = new String(bytes, StandardCharsets.UTF_8);
        if (raw.startsWith("/")
            || raw.contains("path=/")
            || raw.contains("GNU.sparse")
            || raw.contains("SCHILY.realsize"))
          throw new ArchiveException(UNSAFE, "Unsafe TAR extension");
        break;
      default:
        throw new ArchiveException(UNSAFE, "TAR special type");
    }
    if (record[0] == '/') throw new ArchiveException(UNSAFE, "Absolute TAR path");
    return record;
  }
}
