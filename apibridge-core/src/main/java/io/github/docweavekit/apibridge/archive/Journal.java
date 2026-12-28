package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;

/** Tracks only names created or moved by this execution. Never walks a directory to clean it. */
final class Journal {
  static BasicFileAttributes stat(Path p) throws IOException {
    try {
      return Files.readAttributes(p, BasicFileAttributes.class, NOFOLLOW_LINKS);
    } catch (NoSuchFileException missing) {
      return null;
    }
  }

  static void parents(Path p) throws IOException {
    if (p == null) return;
    Path q = p.getRoot();
    for (Path component : p) {
      q = q.resolve(component);
      BasicFileAttributes a = stat(q);
      if (a != null && !a.isDirectory())
        throw new ArchiveException(UNSAFE, "Unsafe directory component");
    }
  }

  static final class Identity {
    final BasicFileAttributes before;

    Identity(BasicFileAttributes before) {
      this.before = before;
    }

    Identity(Path p) throws IOException {
      before = stat(p);
      if (before == null) throw new NoSuchFileException(p.toString());
    }

    void verify(Path p, boolean content) throws IOException {
      parents(p.getParent());
      BasicFileAttributes now = stat(p);
      if (now == null
          || now.isSymbolicLink()
          || before.isDirectory() != now.isDirectory()
          || !Objects.equals(before.fileKey(), now.fileKey())
          || (before.fileKey() == null
              && content
              && !before.creationTime().equals(now.creationTime()))
          || (content
              && (before.size() != now.size()
                  || !before.lastModifiedTime().equals(now.lastModifiedTime()))))
        throw new ArchiveException(UNSAFE, "File identity changed");
    }
  }

  static void move(Path from, Path to) throws IOException {
    if (stat(to) != null) throw new ArchiveException(CONFLICT, "Target changed");
    try {
      Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(from, to);
    }
  }

  private static final class Owned {
    Path path, restore;
    boolean published;
    Identity id;

    Owned(Path path) {
      this.path = path;
    }
  }

  private final Map<Path, Owned> owned = new LinkedHashMap<>();
  private final Operation op;
  Path work;

  Journal(Operation op) {
    this.op = op;
  }

  private Path add(Path p, boolean publish) throws IOException {
    Owned item = new Owned(p);
    owned.put(p, item);
    item.published = publish;
    item.id = new Identity(p);
    return p;
  }

  void start(Path parent) throws IOException {
    work = add(Files.createTempDirectory(parent, ".apibridge-"), false);
  }

  Path downloadTemp(Path parent) throws IOException {
    return add(Files.createTempFile(parent, ".apibridge-", ".part"), false);
  }

  void finishDownload(Path temp, Path dest, Identity old) throws IOException {
    owned.get(temp).id.verify(temp, false);
    if (old == null) move(temp, dest);
    else {
      old.verify(dest, true);
      try {
        Files.move(temp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException unsupported) {
        Files.move(temp, dest, StandardCopyOption.REPLACE_EXISTING);
      }
    }
    // The downloaded root is now caller-owned, even if extraction subsequently fails.
    owned.remove(temp);
  }

  Path temp() throws IOException {
    return add(Files.createTempFile(work, "part-", ".tmp"), false);
  }

  void discard(Path p) throws IOException {
    Owned item = owned.get(p);
    item.id.verify(p, false);
    Files.delete(p);
    owned.remove(p);
  }

  void mkdir(Path p) throws IOException {
    parents(p.getParent());
    add(Files.createDirectory(p), true);
  }

  void backup(Path target, Identity original) throws IOException {
    original.verify(target, true);
    op.reserve(original.before.size());
    Path copy = work.resolve(UUID.randomUUID().toString());
    move(target, copy);
    Owned item = new Owned(copy);
    item.id = original;
    item.restore = target;
    owned.put(copy, item);
  }

  void publish(Path from, Path to) throws IOException {
    parents(to.getParent());
    Owned item = owned.get(from);
    item.id.verify(from, false);
    item.id = new Identity(from);
    move(from, to);
    owned.remove(from);
    item.path = to;
    item.published = true;
    owned.put(to, item);
  }

  void publishTree(Path tree, Path destination) throws IOException {
    parents(destination.getParent());
    for (Owned item : owned.values())
      if (item.path.startsWith(tree)) item.id.verify(item.path, !item.id.before.isDirectory());
    move(tree, destination);
    for (Owned item : owned.values())
      if (item.path.startsWith(tree)) item.path = destination.resolve(tree.relativize(item.path));
  }

  void cleanup(ArchiveException failure) {
    List<Owned> list = new ArrayList<>(owned.values());
    Collections.reverse(list);
    for (Owned item : list) {
      if (failure == null && item.published) continue;
      Path p = item.path;
      try {
        if (item.id == null) throw new IOException("Unverified file");
        item.id.verify(
            p, (item.published && !item.id.before.isDirectory()) || item.restore != null);
        if (item.restore != null && failure != null) {
          parents(item.restore.getParent());
          move(p, item.restore);
        } else Files.delete(p);
        if (item.restore != null) op.working -= item.id.before.size();
      } catch (IOException | RuntimeException e) {
        if (failure != null) failure.residue(p, e);
        else {
          op.warnings.add("Cleanup failed");
          op.recovery.add(p);
        }
      }
    }
  }
}
