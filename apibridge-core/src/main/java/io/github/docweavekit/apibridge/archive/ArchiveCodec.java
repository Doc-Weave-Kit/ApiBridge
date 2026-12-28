package io.github.docweavekit.apibridge.archive;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Set;

/**
 * Trusted, stateless providers. A new decoder is opened for each visit. Do not write entries to
 * disk or close the sink. All content must flow through entry().
 */
public interface ArchiveCodec {
  interface SecurityCheck {
    void check() throws IOException;
  }

  Set<ArchiveFormat> formats();

  void read(
      ArchiveFormat format,
      Path archive,
      String logicalName,
      Charset charset,
      ExtractLimits limits,
      SecurityCheck check,
      Sink sink)
      throws IOException;

  interface Sink {
    /**
     * Synchronously consumes the stream up to entry EOF. Use -1 for unknown sizes. Only regular
     * files and empty directories are permitted. Reject all special entries.
     */
    void entry(String name, boolean directory, long size, long compressedSize, InputStream data)
        throws IOException;
  }
}
