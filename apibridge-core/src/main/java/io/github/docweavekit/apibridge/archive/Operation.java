package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static io.github.docweavekit.apibridge.archive.ArchiveFormat.*;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import java.util.zip.ZipException;

/** All state, including quotas and rollback, belongs to this execution. */
final class Operation {
  final Extraction x;
  final ExtractLimits limits;
  final Journal journal = new Journal(this);
  final Targets targets;
  final Codecs codecs;
  final Map<Path, Targets.File> plan = new LinkedHashMap<>();
  final List<Path> files = new ArrayList<>(),
      retained = new ArrayList<>(),
      replaced = new ArrayList<>(),
      recovery = new ArrayList<>();
  final List<String> archives = new ArrayList<>(),
      deleted = new ArrayList<>(),
      warnings = new ArrayList<>(),
      skipped = new ArrayList<>();
  final Map<Path, String> renamed = new LinkedHashMap<>();
  final long start = System.nanoTime();
  long extractionStart, last, output, decoded, working, peak, metadata, downloaded = -1, ratioLimit;
  int entries, currentDepth;
  boolean incomplete;
  String currentEntry, currentArchive;
  Phase phase = Phase.EXTRACT;

  Operation(Extraction x) throws IOException {
    this.x = x;
    targets = new Targets(this);
    limits = x.limits;
    codecs = new Codecs(x.loader, x.codecs);
  }

  static long add(long value, long delta, long max) throws ArchiveException {
    if (delta < 0 || value > max - delta)
      throw new ArchiveException(LIMIT, "Archive resource limit exceeded");
    return value + delta;
  }

  void reserve(long n) throws ArchiveException {
    working = add(working, n, limits.maxWorkingBytes);
    peak = Math.max(peak, working);
  }

  void discard(Path temp, long n) throws IOException {
    journal.discard(temp);
    working -= n;
  }

  void check() throws ArchiveException {
    if (Thread.currentThread().isInterrupted())
      throw new ArchiveException(CANCELLED, "Interrupted");
    try {
      x.requestCancel.check();
      x.cancel.check();
    } catch (RuntimeException e) {
      throw new ArchiveException(CANCELLED, "Cancelled", phase, x.root, e);
    }
    if (phase != Phase.DOWNLOAD && System.nanoTime() - extractionStart >= limits.timeout.toNanos())
      throw new ArchiveException(LIMIT, "Extraction deadline");
  }

  private void notifyProgress(boolean force) throws ArchiveException {
    long now = System.nanoTime();
    if (force || now - last >= 100000000) {
      last = now;
      try {
        x.progress.accept(new ExtractProgress(this));
      } catch (RuntimeException e) {
        throw new ArchiveException(CALLBACK, "Progress callback", phase, x.root, e);
      }
    }
  }

  private void validate() throws IOException {
    Journal.parents(x.root.getParent());
    Journal.parents(x.out);
    BasicFileAttributes root = Journal.stat(x.root);
    if (root != null && !root.isRegularFile())
      throw new ArchiveException(UNSAFE, "Expected regular source");
    if (x.expected != null) codecs.require(x.expected);
  }

  private void download() throws IOException {
    Journal.Identity old = Journal.stat(x.root) == null ? null : new Journal.Identity(x.root);
    Path temp = journal.downloadTemp(x.root.getParent());
    downloaded = 0;
    notifyProgress(true);
    check();
    try (OutputStream file =
        Files.newOutputStream(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
      x.request.downloadTo(
          new OutputStream() {
            public void write(int value) throws IOException {
              write(new byte[] {(byte) value}, 0, 1);
            }

            public void write(byte[] b, int offset, int n) throws IOException {
              check();
              reserve(n);
              if (limits.reserveBytes > 0
                  && Files.getFileStore(temp).getUsableSpace() - n < limits.reserveBytes)
                throw new ArchiveException(LIMIT, "Disk reserve");
              file.write(b, offset, n);
              downloaded += n;
              notifyProgress(false);
            }
          });
    }
    check();
    journal.finishDownload(temp, x.root, old);
  }

  ExtractResult run() throws IOException {
    Journal.Identity source;
    try {
      if (x.request != null) phase = Phase.DOWNLOAD;
      validate();
      if (x.request != null) {
        check();
        download();
      }
      phase = Phase.EXTRACT;
      extractionStart = System.nanoTime();
      source = new Journal.Identity(x.root);
      check();
      long size = source.before.size();
      ratioLimit =
          limits.maxRatio == 0 || size > Long.MAX_VALUE / limits.maxRatio
              ? Long.MAX_VALUE
              : size * limits.maxRatio;
      String name = x.root.getFileName().toString();
      ArchiveFormat format = Formats.detect(x.root, name);
      if (format == null
          || format != x.expected && x.expected != null
          || protectedZip(x.root, name, format))
        throw new ArchiveException(UNSUPPORTED, "Unsupported, protected or unexpected root format");
      codecs.require(format);
      Path ancestor = x.out;
      while (Journal.stat(ancestor) == null) ancestor = ancestor.getParent();
      journal.start(ancestor);
      visit(x.root, name, format, x.out, name, 1);
      notifyProgress(true);
      check();
      long reconciled = 0;
      for (Targets.File f : plan.values())
        reconciled = add(reconciled, f.size, limits.maxOutputBytes);
      if (output != reconciled) throw new ArchiveException(LIMIT, "Final ledger mismatch");
      phase = Phase.PUBLISH;
      notifyProgress(true);
      check();
      source.verify(x.root, true);
      Deque<Path> missing = new ArrayDeque<>();
      for (Path p = x.out.getParent(); p != null && Journal.stat(p) == null; p = p.getParent())
        missing.push(p);
      while (!missing.isEmpty()) journal.mkdir(missing.pop());
      targets.publish();
      check();
    } catch (StackOverflowError overflow) {
      ArchiveException failure =
          new ArchiveException(LIMIT, "Decoder stack exhausted", phase, x.root, overflow);
      journal.cleanup(failure);
      throw failure;
    } catch (Exception e) {
      ArchiveException.Kind kind =
          e instanceof ArchiveException
              ? ((ArchiveException) e).kind
              : Thread.currentThread().isInterrupted()
                  ? CANCELLED
                  : phase == Phase.PUBLISH
                      ? PUBLICATION
                      : e instanceof ZipException || e instanceof EOFException ? CORRUPT : IO;
      ArchiveException error =
          new ArchiveException(
              kind,
              e instanceof ArchiveException ? e.getMessage() : "Archive operation failed",
              phase,
              x.root,
              e);
      journal.cleanup(error);
      if (e instanceof io.github.docweavekit.apibridge.ApiException) {
        if (!error.getRecoveryPaths().isEmpty()) {
          ArchiveException cleanup = new ArchiveException(CLEANUP, "Download cleanup failed");
          for (Path path : error.getRecoveryPaths())
            cleanup.residue(path, new IOException("Unremoved staging file"));
          e.addSuppressed(cleanup);
        }
        throw (io.github.docweavekit.apibridge.ApiException) e;
      }
      throw error;
    }
    // Commit boundary. Only warnings are possible after this point.
    phase = Phase.CLEANUP;
    journal.cleanup(null);
    if (downloaded >= 0) working -= downloaded;
    if (!incomplete && x.delete != DeletePolicy.NONE) {
      try {
        check();
        source.verify(x.root, true);
        Files.delete(x.root);
        deleted.add(x.root.getFileName().toString());
      } catch (IOException | RuntimeException failure) {
        warnings.add("Root deletion skipped or failed");
        recovery.add(x.root);
      }
    }
    try {
      notifyProgress(true);
    } catch (ArchiveException e) {
      warnings.add("Cleanup callback failed");
    }
    for (Path p : plan.keySet()) {
      try {
        x.file.accept(p);
      } catch (RuntimeException e) {
        warnings.add("File callback failed");
      }
    }
    return new ExtractResult(this);
  }

  private boolean protectedZip(Path p, String name, ArchiveFormat f) throws IOException {
    return f == ZIP
        && !x.containers
        && (Formats.protectedName(name)
            || ZipIndex.read(p, x.charset, limits, this::check).document);
  }

  private void visit(Path input, String name, ArchiveFormat f, Path base, String lineage, int depth)
      throws IOException {
    check();
    currentArchive = lineage;
    currentDepth = depth;
    currentEntry = null;
    archives.add(lineage);
    notifyProgress(depth == 1);
    try {
      codecs
          .require(f)
          .read(
              f,
              input,
              name,
              x.charset,
              limits,
              this::check,
              (raw, dir, size, compressed, in) -> {
                check();
                currentArchive = lineage;
                currentDepth = depth;
                currentEntry = raw;
                if (entries >= limits.maxEntries)
                  throw new ArchiveException(LIMIT, "Too many entries");
                entries++;
                Path dest = targets.entry(base, raw, dir);
                if (dest.equals(x.root)) throw new ArchiveException(UNSAFE, "Source collision");
                Journal.parents(dest.getParent());
                metadata =
                    add(
                        metadata,
                        2L * (dest.toString().length() + lineage.length() + raw.length()),
                        limits.maxMetadataBytes);
                if (dir) {
                  if (size > 0 || in.read() != -1)
                    throw new ArchiveException(CORRUPT, "Directory carries data");
                  if (!x.flat) targets.directory(dest);
                  return;
                }
                stage(dest, in, size, lineage + "!/" + raw, depth);
              });
    } catch (IllegalArgumentException e) {
      throw new ArchiveException(CORRUPT, "Invalid archive metadata", phase, x.root, e);
    }
  }

  private void stage(Path dest, InputStream data, long declared, String descriptor, int depth)
      throws IOException {
    String name = dest.getFileName().toString();
    Path temp = journal.temp();
    byte[] prefix = new byte[512];
    int n = 0;
    while (n < 512) {
      check();
      int k = data.read(prefix, n, 512 - n);
      if (k < 0) break;
      n += k;
    }
    ArchiveFormat type = Formats.detect(n == 512 ? prefix : Arrays.copyOf(prefix, n), name);
    boolean candidate =
        type != null && !(type == ZIP && Formats.protectedName(name) && !x.containers);
    boolean limit = x.recursive && depth >= (x.depth > 0 ? x.depth : limits.maxDepth);
    boolean charge =
        (!candidate || !x.recursive || limit || x.delete != DeletePolicy.ALL)
            && x.conflict != ConflictPolicy.OVERWRITE
            && !(x.conflict == ConflictPolicy.SKIP
                && (plan.containsKey(dest) || Journal.stat(dest) != null));
    long bytes = 0;
    try (OutputStream out =
        Files.newOutputStream(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
      byte[] buffer = new byte[65536];
      System.arraycopy(prefix, 0, buffer, 0, n);
      while (n >= 0) {
        check();
        decoded = add(decoded, n, Math.min(limits.maxDecodedBytes, ratioLimit));
        reserve(n);
        bytes = add(bytes, n, Long.MAX_VALUE);
        if (charge) add(output, bytes, limits.maxOutputBytes);
        if (limits.reserveBytes > 0
            && Files.getFileStore(temp).getUsableSpace() - n < limits.reserveBytes)
          throw new ArchiveException(LIMIT, "Disk reserve");
        out.write(buffer, 0, n);
        notifyProgress(false);
        n = data.read(buffer);
      }
    }
    if (declared >= 0 && declared != bytes)
      throw new ArchiveException(CORRUPT, "Entry size mismatch");
    check();
    boolean archive = candidate && !protectedZip(temp, name, type);
    if (archive && x.recursive) {
      if (limit) {
        if (x.depthPolicy == DepthLimitPolicy.FAIL)
          throw new ArchiveException(LIMIT, "Archive depth");
        incomplete = true;
      } else {
        Path base = dest.getParent();
        if (!x.flat && (type == ZIP || type == TAR || type == SEVEN_Z)) {
          int dot = name.lastIndexOf('.');
          base = targets.entry(base, dot > 0 ? name.substring(0, dot) : name + ".contents", true);
          targets.directory(base);
        }
        visit(temp, name, type, base, descriptor, depth + 1);
        if (x.delete == DeletePolicy.ALL) {
          discard(temp, bytes);
          deleted.add(descriptor);
          return;
        }
      }
    }
    targets.keep(dest, temp, bytes, archive, descriptor);
  }
}
