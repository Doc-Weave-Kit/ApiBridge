package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;
import static io.github.docweavekit.apibridge.archive.CodecTest.*;
import static org.junit.Assert.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.Stream;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

public class ExtractionTest {
  @Rule public TemporaryFolder tmp = new TemporaryFolder();
  Path dir, root, out;
  byte[] one = {1}, two = {2, 2};

  @Before
  public void init() {
    dir = tmp.getRoot().toPath();
    root = dir.resolve("in.zip");
    out = dir.resolve("out");
  }

  Extraction job(byte[] bytes) throws Exception {
    Files.write(root, bytes);
    return Archives.open(root).extractTo(out);
  }

  static ExtractLimits cap(long n) {
    return ExtractLimits.builder().maxOutputBytes(n).build();
  }

  static ArchiveException fails(ArchiveException.Kind kind, Extraction job) {
    ArchiveException e = assertThrows(ArchiveException.class, job::execute);
    assertEquals(e.toString() + " " + e.getCause(), kind, e.kind);
    return e;
  }

  void clean() throws Exception {
    try (Stream<Path> s = Files.walk(dir)) {
      assertFalse(s.anyMatch(p -> p.getFileName().toString().startsWith(".apibridge-")));
    }
  }

  // 1000 bytes per GiB. Pad each GZIP member using FEXTRA to exactly 4000 bytes.
  byte[] member(int n) throws Exception {
    byte[] raw = gzip(new byte[n]), padded = new byte[4000];
    int len = 4000 - raw.length - 2;
    System.arraycopy(raw, 0, padded, 0, 10);
    padded[3] = 4;
    padded[10] = (byte) len;
    padded[11] = (byte) (len >> 8);
    System.arraycopy(raw, 10, padded, 12 + len, raw.length - 10);
    return padded;
  }

  byte[] batch(int n) throws Exception {
    byte[] raw =
        zip(
            "a.csv.gz",
            member(4750),
            "b.csv.gz",
            member(4750),
            "c.csv.gz",
            member(4750),
            "d.csv.gz",
            member(n - 14250),
            "extra.csv",
            new byte[1000]);
    byte[] padded = Arrays.copyOf(raw, 15000);
    int len = 15000 - raw.length;
    padded[raw.length - 2] = (byte) len;
    padded[raw.length - 1] = (byte) (len >> 8);
    return padded;
  }

  @Test
  public void quotaExample() throws Exception {
    ExtractResult once = job(batch(19500)).deleteSource().limits(cap(20000)).execute();
    assertEquals(17000, once.getOutputBytes());
    assertEquals(4, once.getRetainedArchives().size());
    assertFalse(Files.exists(root));
    Path old = Files.write(out.resolve("extra.csv"), two);
    for (int n : new int[] {19500, 19001}) {
      fails(
          LIMIT,
          job(batch(n))
              .recursive()
              .deleteSource()
              .onConflict(ConflictPolicy.OVERWRITE)
              .limits(cap(20000)));
      assertTrue(Files.exists(root));
      assertArrayEquals(two, Files.readAllBytes(old));
      assertFalse(Files.exists(out.resolve("a.csv")));
      clean();
    }
    ExtractResult ok =
        job(batch(19000))
            .recursive()
            .deleteSource()
            .onConflict(ConflictPolicy.OVERWRITE)
            .limits(cap(20000))
            .execute();
    assertEquals(20000, ok.getOutputBytes());
    assertEquals(36000, ok.getTotalBytes());
    assertEquals(5, ok.getFiles().size());
    assertEquals(0, ok.getWorkingBytes());
    assertEquals(
        20500,
        job(batch(19500))
            .recursive()
            .deleteSource()
            .onConflict(ConflictPolicy.OVERWRITE)
            .limits(cap(20500))
            .execute()
            .getOutputBytes());
    assertEquals(
        36500,
        job(batch(19500))
            .recursive()
            .deleteSource(DeletePolicy.ROOT_ONLY)
            .onConflict(ConflictPolicy.OVERWRITE)
            .execute()
            .getOutputBytes());
    assertFalse(Files.exists(root));
    clean();
  }

  @Test
  public void unknownSizesAndIndependentLimits() throws Exception {
    byte[] nested = zip("a.gz", gzip(one), "b.gz", gzip(new byte[300000]));
    for (ExtractLimits l :
        new ExtractLimits[] {
          cap(300000),
          ExtractLimits.builder().maxDecodedBytes(300001).build(),
          ExtractLimits.builder().maxWorkingBytes(300001).build(),
          ExtractLimits.builder().maxEntries(2).build(),
          ExtractLimits.builder().maxRatio(1).build(),
          ExtractLimits.builder().reserveBytes(Long.MAX_VALUE).build()
        }) {
      fails(LIMIT, job(nested).recursive().deleteSource().limits(l));
      assertFalse(Files.exists(out));
      assertTrue(Files.exists(root));
      clean();
    }
    assertEquals(
        1,
        job(zip("a.gz", gzip(one)))
            .recursive()
            .deleteSource()
            .limits(cap(1))
            .execute()
            .getOutputBytes());
    assertThrows(ArchiveException.class, () -> Operation.add(Long.MAX_VALUE, 1, Long.MAX_VALUE));
    assertEquals(Long.MAX_VALUE, Operation.add(Long.MAX_VALUE - 1, 1, Long.MAX_VALUE));
  }

  @Test
  public void conflicts() throws Exception {
    byte[] z = zip("a/x.csv", two, "b/x.csv", one);
    fails(CONFLICT, job(z).flatten());
    assertEquals(
        1,
        job(z)
            .flatten()
            .onConflict(ConflictPolicy.OVERWRITE)
            .limits(cap(1))
            .execute()
            .getOutputBytes());
    ExtractResult skip = job(z).flatten().onConflict(ConflictPolicy.SKIP).limits(cap(1)).execute();
    assertEquals(0, skip.getOutputBytes());
    assertEquals(2, skip.getSkippedFiles().size());
    ExtractResult rename = job(z).flatten().onConflict(ConflictPolicy.RENAME).execute();
    assertEquals(2, rename.getRenamedFiles().size());
    assertEquals(3, rename.getOutputBytes());
    assertArrayEquals(two, Files.readAllBytes(out.resolve("x_1.csv")));
    assertArrayEquals(one, Files.readAllBytes(out.resolve("x_2.csv")));
    clean();
  }

  @Test
  public void depthAndContainers() throws Exception {
    byte[] z = zip("nested.zip", zip("d/中", two));
    fails(LIMIT, job(z).recursive(1).onDepthLimit(DepthLimitPolicy.FAIL));
    fails(LIMIT, job(z).recursive(1).limits(cap(1)));
    assertEquals(
        ExtractResult.Status.INCOMPLETE, job(z).recursive(1).deleteSource().execute().getStatus());
    assertTrue(Files.exists(root));
    assertEquals(2, job(z).recursive().deleteSource().execute().getOutputBytes());
    assertTrue(Files.exists(out.resolve("nested/d/中")));
    byte[] doc = zip("[Content_Types].xml", two);
    byte[] docs = zip("x.xlsx", doc, "y.docx", doc, "other", doc, "z.jar", zip("t", one));
    fails(LIMIT, job(docs).recursive().deleteSource().limits(cap(1)));
    assertEquals(4, job(docs).recursive().deleteSource().execute().getFiles().size());
    assertTrue(Files.exists(out.resolve("other")));
    fails(UNSUPPORTED, job(doc));
  }

  @Test
  public void unsafe() throws Exception {
    Files.createDirectory(out);
    for (String name :
        new String[] {
          "../x", "a/../b", "/a", "a\\b", "c:x", "CON.txt", "a//x", "x.", "a:b", "a/./b"
        }) {
      fails(UNSAFE, job(zip(name, one)).flatten());
      clean();
    }
    fails(CONFLICT, job(zip("p", one, "P", two)));
    fails(CONFLICT, job(zip("p", one, "p/q", two)));
    Files.createSymbolicLink(out.resolve("escape"), dir);
    fails(UNSAFE, job(zip("escape/file", one)));
    assertFalse(Files.exists(dir.resolve("file")));
    Files.write(root, zip("in.zip", one));
    fails(UNSAFE, Archives.open(root).extractTo(dir).onConflict(ConflictPolicy.OVERWRITE));
    clean();
  }

  @Test
  public void rollbackAndReplacement() throws Exception {
    Files.createDirectory(out);
    Path path = Files.write(out.resolve("a"), two);
    byte[] z = zip("a", one, "b", two);
    for (boolean replace : new boolean[] {false, true}) {
      ArchiveException error =
          fails(
              CANCELLED,
              job(z)
                  .deleteSource()
                  .onConflict(ConflictPolicy.OVERWRITE)
                  .cancellation(
                      () -> {
                        try {
                          if (Files.exists(path) && Files.size(path) == 1) {
                            if (replace) {
                              Files.move(path, dir.resolve("away"));
                              Files.write(path, new byte[] {9, 9, 9});
                            }
                            throw new IllegalStateException();
                          }
                        } catch (IOException e) {
                          throw new UncheckedIOException(e);
                        }
                      }));
      assertTrue(Files.exists(root));
      assertFalse(Files.exists(out.resolve("b")));
      if (!replace) {
        assertArrayEquals(two, Files.readAllBytes(path));
        clean();
      } else {
        assertEquals(3, Files.size(path));
        assertFalse(error.getRecoveryPaths().isEmpty());
        assertTrue(
            error.getRecoveryPaths().stream()
                .anyMatch(p -> Files.isRegularFile(p) && !p.equals(path)));
      }
    }
  }

  @Test
  public void cancellationAndPostCommitErrors() throws Exception {
    AtomicInteger checks = new AtomicInteger();
    fails(
        CANCELLED,
        job(gzip(new byte[4000000]))
            .cancellation(
                () -> {
                  if (checks.incrementAndGet() == 20) throw new IllegalStateException();
                }));
    assertFalse(Files.exists(out));
    clean();
    AtomicBoolean publishing = new AtomicBoolean();
    fails(
        CANCELLED,
        job(zip("x", one))
            .onProgress(p -> publishing.set(p.phase == Phase.PUBLISH))
            .cancellation(
                () -> {
                  if (publishing.get()) throw new IllegalStateException();
                }));
    assertFalse(Files.exists(out));
    clean();
    ExtractResult r =
        job(zip("x", one))
            .deleteSource()
            .cancellation(
                () -> {
                  if (Files.exists(out.resolve("x")))
                    try {
                      Files.move(root, dir.resolve("saved"));
                      Files.write(root, two);
                    } catch (IOException e) {
                      throw new UncheckedIOException(e);
                    }
                })
            .onFileExtracted(
                p -> {
                  assertTrue(Files.exists(p));
                  throw new IllegalStateException();
                })
            .execute();
    assertEquals(ExtractResult.Status.COMPLETE_WITH_WARNINGS, r.getStatus());
    assertArrayEquals(two, Files.readAllBytes(root));
    clean();
  }

  @Test
  public void independentJobs() throws Exception {
    Files.write(root, zip("x", one));
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<ExtractResult>> jobs = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        Path dest = dir.resolve("dest" + i);
        jobs.add(pool.submit(() -> Archives.open(root).extractTo(dest).execute()));
      }
      for (Future<ExtractResult> f : jobs) assertEquals(1, f.get().getOutputBytes());
    } finally {
      pool.shutdownNow();
    }
    clean();
  }
}
