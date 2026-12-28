package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Resolve portable names and reserve destinations before commit. */
final class Targets {
  private static final Pattern RESERVED =
      Pattern.compile("(?i)(con|prn|aux|nul|conin\\$|conout\\$|(?:com|lpt)[0-9¹²³]) *(\\..*)?");
  private final Operation op;
  private final Extraction x;
  private final Map<String, Path> names = new HashMap<>();
  final Set<Path> dirs = new LinkedHashSet<>();
  private final Map<Path, Integer> suffixes = new HashMap<>();

  Targets(Operation op) {
    this.op = op;
    x = op.x;
  }

  private String key(Path p) {
    return Normalizer.normalize(p.toString(), Normalizer.Form.NFC).toUpperCase(Locale.ROOT);
  }

  Path entry(Path base, String raw, boolean dir) throws IOException {
    if (raw == null || raw.length() > x.limits.maxPathLength)
      throw new ArchiveException(LIMIT, "Entry name length");
    String name = dir && raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
    for (String part : name.split("/", -1)) {
      if (part.isEmpty()
          || part.endsWith(".")
          || part.endsWith(" ")
          || RESERVED.matcher(part).matches()
          || part.matches("(?s).*[\\x00-\\x1f\\\\:*?\"<>|].*"))
        throw new ArchiveException(UNSAFE, "Unsafe entry name");
    }
    Path p = base.resolve(name);
    if (!p.startsWith(x.out) || p.toString().length() > x.limits.maxPathLength)
      throw new ArchiveException(LIMIT, "Output path length");
    return x.flat ? x.out.resolve(p.getFileName()) : p;
  }

  private BasicFileAttributes validate(Path p) throws IOException {
    Path other = names.get(key(p));
    if (other != null && !other.equals(p))
      throw new ArchiveException(CONFLICT, "Ambiguous path spelling");
    BasicFileAttributes a = Journal.stat(p);
    if (p.equals(x.root)
        || p.startsWith(op.journal.work)
        || (a != null && (a.isSymbolicLink() || Files.isSameFile(p, x.root))))
      throw new ArchiveException(UNSAFE, "Source, link or work path collision");
    return a;
  }

  void directory(Path p) throws IOException {
    Deque<Path> chain = new ArrayDeque<>();
    for (Path q = p; !q.equals(x.out) && !dirs.contains(q); q = q.getParent()) chain.push(q);
    while (!chain.isEmpty()) {
      Path q = chain.pop();
      BasicFileAttributes a = validate(q);
      if (op.plan.containsKey(q) || a != null && !a.isDirectory())
        throw new ArchiveException(CONFLICT, "File blocks directory");
      op.metadata =
          Operation.add(op.metadata, 2L * q.toString().length(), x.limits.maxMetadataBytes);
      names.put(key(q), q);
      dirs.add(q);
    }
  }

  static final class File {
    final Path temp;
    final long size;
    final boolean archive;
    final Journal.Identity original;

    File(Path temp, long size, boolean archive, Journal.Identity original) {
      this.temp = temp;
      this.size = size;
      this.archive = archive;
      this.original = original;
    }
  }

  void keep(Path requested, Path temp, long bytes, boolean archive, String descriptor)
      throws IOException {
    Path target = requested;
    Journal.Identity original = null;
    directory(target.getParent());
    for (; ; ) {
      op.check();
      BasicFileAttributes a = validate(target);
      File prior = op.plan.get(target);
      if (dirs.contains(target) || a != null && !a.isRegularFile())
        throw new ArchiveException(CONFLICT, "Directory or special target");
      if (prior == null && a == null) break;
      switch (x.conflict) {
        case FAIL:
          throw new ArchiveException(CONFLICT, "Output already exists");
        case SKIP:
          op.skipped.add(descriptor);
          op.discard(temp, bytes);
          return;
        case RENAME:
          String name = requested.getFileName().toString();
          int dot = name.lastIndexOf('.');
          if (dot <= 0) dot = name.length();
          int seq = suffixes.merge(requested, 1, Integer::sum);
          target =
              requested.resolveSibling(name.substring(0, dot) + "_" + seq + name.substring(dot));
          if (target.toString().length() > x.limits.maxPathLength)
            throw new ArchiveException(LIMIT, "Renamed path too long");
          continue;
        case OVERWRITE:
          if (prior != null) original = prior.original;
          else if (a != null) original = new Journal.Identity(a);
          if (prior != null) {
            op.discard(prior.temp, prior.size);
            op.output -= prior.size;
          }
          op.replaced.add(target);
          break;
      }
      break;
    }
    if (!requested.equals(target)) op.renamed.put(target, descriptor);
    names.put(key(target), target);
    op.output =
        Operation.add(
            op.output,
            bytes,
            x.conflict == ConflictPolicy.OVERWRITE ? Long.MAX_VALUE : x.limits.maxOutputBytes);
    op.plan.put(target, new File(temp, bytes, archive, original));
  }

  void publish() throws IOException {
    Journal j = op.journal;
    Journal.parents(x.out);
    boolean fresh = Journal.stat(x.out) == null;
    Path base = fresh ? j.work.resolve("tree") : x.out;
    if (fresh) j.mkdir(base);
    for (Path p : dirs) {
      op.check();
      Path q = base.resolve(x.out.relativize(p));
      Journal.parents(q);
      if (Journal.stat(q) == null) j.mkdir(q);
    }
    for (Map.Entry<Path, File> entry : op.plan.entrySet()) {
      op.check();
      Path target = entry.getKey();
      File file = entry.getValue();
      Path path = base.resolve(x.out.relativize(target));
      if (file.original != null) j.backup(path, file.original);
      j.publish(file.temp, path);
      op.working -= file.size;
      (file.archive ? op.retained : op.files).add(target);
    }
    op.check();
    if (fresh) j.publishTree(base, x.out);
  }
}
