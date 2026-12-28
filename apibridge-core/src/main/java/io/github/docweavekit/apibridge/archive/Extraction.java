package io.github.docweavekit.apibridge.archive;

import static java.util.Objects.requireNonNull;

import io.github.docweavekit.apibridge.CancellationCheck;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/** Caller-confined configuration. Every execution has a fresh journal and resource counters. */
public final class Extraction {
  final Path root, out;
  io.github.docweavekit.apibridge.Request request;
  CancellationCheck requestCancel = () -> {};

  /** Used by Download.extractTo. The request is consumed only on execution. */
  public static Extraction afterDownload(
      io.github.docweavekit.apibridge.Request request,
      Path source,
      Path output,
      CancellationCheck check) {
    Extraction job = new Extraction(source, output);
    job.request = requireNonNull(request);
    job.requestCancel = requireNonNull(check);
    return job;
  }

  boolean recursive, flat, containers;
  int depth;
  Charset charset = StandardCharsets.UTF_8;
  ConflictPolicy conflict = ConflictPolicy.FAIL;
  DeletePolicy delete = DeletePolicy.NONE;
  DepthLimitPolicy depthPolicy = DepthLimitPolicy.KEEP;
  ArchiveFormat expected;
  ExtractLimits limits = ExtractLimits.builder().build();
  CancellationCheck cancel = () -> {};
  Consumer<ExtractProgress> progress = p -> {};
  Consumer<Path> file = p -> {};
  ClassLoader loader = Thread.currentThread().getContextClassLoader();
  final List<ArchiveCodec> codecs = new ArrayList<>();

  Extraction(Path root, Path out) {
    this.root = absolute(root);
    this.out = absolute(out);
    if (this.root.getParent() == null || this.out.startsWith(this.root))
      throw new IllegalArgumentException("Source and output overlap");
  }

  private static Path absolute(Path path) {
    Path p = path.toAbsolutePath();
    for (Path segment : p)
      if (segment.toString().equals("..")) throw new IllegalArgumentException("Parent traversal");
    return p.normalize();
  }

  public Extraction recursive() {
    recursive = true;
    depth = 0;
    return this;
  }

  public Extraction recursive(int maxDepth) {
    if (maxDepth < 1) throw new IllegalArgumentException("depth");
    recursive = true;
    depth = maxDepth;
    return this;
  }

  public Extraction once() {
    recursive = false;
    depth = 0;
    return this;
  }

  public Extraction flatten() {
    flat = true;
    return this;
  }

  public Extraction expandContainers() {
    containers = true;
    return this;
  }

  public Extraction format(ArchiveFormat type) {
    expected = requireNonNull(type);
    return this;
  }

  public Extraction zipCharset(Charset charset) {
    this.charset = requireNonNull(charset);
    return this;
  }

  public Extraction onConflict(ConflictPolicy policy) {
    conflict = requireNonNull(policy);
    return this;
  }

  public Extraction onDepthLimit(DepthLimitPolicy policy) {
    depthPolicy = requireNonNull(policy);
    return this;
  }

  public Extraction deleteSource() {
    return deleteSource(DeletePolicy.ALL);
  }

  public Extraction deleteSource(DeletePolicy policy) {
    delete = requireNonNull(policy);
    return this;
  }

  public Extraction limits(ExtractLimits limits) {
    this.limits = requireNonNull(limits);
    return this;
  }

  public Extraction cancellation(CancellationCheck check) {
    cancel = requireNonNull(check);
    return this;
  }

  public Extraction onProgress(Consumer<ExtractProgress> fn) {
    progress = requireNonNull(fn);
    return this;
  }

  public Extraction onFileExtracted(Consumer<Path> fn) {
    file = requireNonNull(fn);
    return this;
  }

  public Extraction classLoader(ClassLoader loader) {
    this.loader = requireNonNull(loader);
    return this;
  }

  public Extraction register(ArchiveCodec codec) {
    codecs.add(requireNonNull(codec));
    return this;
  }

  public ExtractResult execute() throws IOException {
    if (depth > limits.maxDepth)
      throw new IllegalArgumentException("Depth exceeds configured safety limit");
    return new Operation(this).run();
  }
}
