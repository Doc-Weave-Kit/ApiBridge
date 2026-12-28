package io.github.docweavekit.apibridge.archive;

import java.time.Duration;

/** Per execution, across all levels. Sizes in bytes except decoder memory (KiB). */
public final class ExtractLimits {
  public static Builder builder() {
    return new Builder();
  }

  public final long maxOutputBytes;
  public final long maxDecodedBytes;
  public final long maxWorkingBytes;
  public final int maxDepth;
  public final int maxEntries;
  public final int maxPathLength;
  public final long maxMetadataBytes;
  public final int maxDecoderMemoryKiB;
  public final Duration timeout;
  public final long maxRatio;
  public final long reserveBytes;

  private ExtractLimits(Builder b) {
    maxOutputBytes = b.maxOutputBytes;
    if (maxOutputBytes <= 0) throw new IllegalArgumentException("maxOutputBytes");
    maxDecodedBytes = b.maxDecodedBytes;
    if (maxDecodedBytes <= 0) throw new IllegalArgumentException("maxDecodedBytes");
    maxWorkingBytes = b.maxWorkingBytes;
    if (maxWorkingBytes <= 0) throw new IllegalArgumentException("maxWorkingBytes");
    maxDepth = b.maxDepth;
    if (maxDepth <= 0) throw new IllegalArgumentException("maxDepth");
    maxEntries = b.maxEntries;
    if (maxEntries <= 0) throw new IllegalArgumentException("maxEntries");
    maxPathLength = b.maxPathLength;
    if (maxPathLength <= 0) throw new IllegalArgumentException("maxPathLength");
    maxMetadataBytes = b.maxMetadataBytes;
    if (maxMetadataBytes <= 0) throw new IllegalArgumentException("maxMetadataBytes");
    maxDecoderMemoryKiB = b.maxDecoderMemoryKiB;
    if (maxDecoderMemoryKiB <= 0) throw new IllegalArgumentException("maxDecoderMemoryKiB");
    timeout = b.timeout;
    if (timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("timeout");
    timeout.toNanos();
    maxRatio = b.maxRatio;
    if (maxRatio < 0) throw new IllegalArgumentException("maxRatio");
    reserveBytes = b.reserveBytes;
    if (reserveBytes < 0) throw new IllegalArgumentException("reserveBytes");
    if (maxDepth > 64) throw new IllegalArgumentException("depth exceeds stack safety bound");
  }

  public static final class Builder {
    private Builder() {}

    private long maxOutputBytes = 20L << 30;

    public Builder maxOutputBytes(long value) {
      maxOutputBytes = value;
      return this;
    }

    private long maxDecodedBytes = 50L << 30;

    public Builder maxDecodedBytes(long value) {
      maxDecodedBytes = value;
      return this;
    }

    private long maxWorkingBytes = 50L << 30;

    public Builder maxWorkingBytes(long value) {
      maxWorkingBytes = value;
      return this;
    }

    private int maxDepth = 10;

    public Builder maxDepth(int value) {
      maxDepth = value;
      return this;
    }

    private int maxEntries = 10000;

    public Builder maxEntries(int value) {
      maxEntries = value;
      return this;
    }

    private int maxPathLength = 4096;

    public Builder maxPathLength(int value) {
      maxPathLength = value;
      return this;
    }

    private long maxMetadataBytes = 16L << 20;

    public Builder maxMetadataBytes(long value) {
      maxMetadataBytes = value;
      return this;
    }

    private int maxDecoderMemoryKiB = 128 * 1024;

    public Builder maxDecoderMemoryKiB(int value) {
      maxDecoderMemoryKiB = value;
      return this;
    }

    private Duration timeout = Duration.ofMinutes(30);

    public Builder timeout(Duration value) {
      timeout = value;
      return this;
    }

    private long maxRatio = 0;

    public Builder maxRatio(long value) {
      maxRatio = value;
      return this;
    }

    private long reserveBytes = 0;

    public Builder reserveBytes(long value) {
      reserveBytes = value;
      return this;
    }

    public ExtractLimits build() {
      return new ExtractLimits(this);
    }
  }
}
