package io.github.docweavekit.apibridge.archive;

public enum ArchiveFormat {
  ZIP,
  GZIP,
  TAR,
  SEVEN_Z,
  BZIP2,
  XZ;

  public String outputName(String name) {
    return Formats.singleName(name, this);
  }
}
