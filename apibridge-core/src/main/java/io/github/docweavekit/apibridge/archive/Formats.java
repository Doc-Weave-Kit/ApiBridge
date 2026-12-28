package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

final class Formats {
  private static boolean starts(byte[] b, int... signature) {
    if (b.length < signature.length) return false;
    for (int i = 0; i < signature.length; i++) if ((b[i] & 255) != signature[i]) return false;
    return true;
  }

  static boolean protectedName(String name) {
    return name.toLowerCase(Locale.ROOT)
        .matches(
            "(?s).*\\.(xlsx|xlsb|xlsm|xltx|xltm|docx|docm|dotx|dotm|pptx|pptm|ppsx|ppsm|potx|jar|war|ear|apk|epub|od[tsgpf]|ott|ots|otp|vsdx)");
  }

  static String singleName(String name, ArchiveFormat type) {
    String n = name.toLowerCase(Locale.ROOT);
    if (n.endsWith(".tgz") || n.endsWith(".txz") || n.endsWith(".tbz2") || n.endsWith(".tbz"))
      return name.substring(0, name.lastIndexOf('.')) + ".tar";
    for (String ext : new String[] {".gz", ".gzip", ".bz2", ".xz", ".bzip2"})
      if (n.endsWith(ext) && name.length() > ext.length())
        return name.substring(0, name.length() - ext.length());
    return name + ".out";
  }

  static ArchiveFormat detect(Path file, String name) throws IOException {
    byte[] b = new byte[(int) Math.min(Files.size(file), 512)];
    try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
      input.readFully(b);
    }
    return detect(b, name);
  }

  static ArchiveFormat detect(byte[] b, String name) throws IOException {
    if (starts(b, 80, 75, 3, 4) || starts(b, 80, 75, 5, 6) || starts(b, 80, 75, 6, 6)) return ZIP;
    if (starts(b, 31, 139)) return GZIP;
    if (starts(b, 55, 122, 188, 175, 39, 28)) return SEVEN_Z;
    if (starts(b, 66, 90, 104)) return BZIP2;
    if (starts(b, 253, 55, 122, 88, 90, 0)) return XZ;
    if (starts(b, 82, 97, 114, 33, 26, 7) || starts(b, 80, 75, 7, 8))
      throw new ArchiveException(UNSUPPORTED, "RAR and split archives are unsupported");
    String n = name.toLowerCase(Locale.ROOT);
    if (b.length == 512
        && b[257] == 'u'
        && b[258] == 's'
        && b[259] == 't'
        && b[260] == 'a'
        && b[261] == 'r') return TAR;
    if (n.endsWith(".tar")) return TAR;
    if (n.matches("(?s).*\\.(zip|gz|gzip|tgz|txz|tbz2?|7z|bz2|xz|bzip2)"))
      throw new ArchiveException(CORRUPT, "Invalid archive signature");
    if (n.matches("(?s).*\\.(rar|zip\\.001|7z\\.001|z01)"))
      throw new ArchiveException(UNSUPPORTED, "Unsupported archive");
    return null;
  }
}
