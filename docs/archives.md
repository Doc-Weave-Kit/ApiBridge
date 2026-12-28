# Archive extraction

Use Java 8 or later with `apibridge-core` for ZIP and GZIP, including nested mixtures.
Core has no runtime dependencies. The [optional module](../apibridge-archive-commons/README.md)
adds 7Z, TAR, XZ and BZIP2. Install the reactor locally and include this dependency
when those formats are needed.

```xml
<dependency>
  <groupId>io.github.doc-weave-kit</groupId>
  <artifactId>apibridge-archive-commons</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Run the [download example](../apibridge-jdk11/src/test/java/io/github/docweavekit/apibridge/ArchiveDownloadTest.java)
with all three transports on loopback, or run the [local examples](../apibridge-core/src/test/java/io/github/docweavekit/apibridge/archive/ExtractionTest.java).

```sh
mvn -pl apibridge-jdk11 -am -Dtest=ArchiveDownloadTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -pl apibridge-core -Dtest=ExtractionTest test
```

## Local files and HTTP

```java
import io.github.docweavekit.apibridge.archive.*;
import java.nio.file.*;
import java.time.Duration;

// Inside a method that throws IOException
Path source = Paths.get("report.zip");
Path output = Paths.get("report");
ExtractResult result = Archives.open(source).extractTo(output)
    .recursive(3).onDepthLimit(DepthLimitPolicy.FAIL)
    .onConflict(ConflictPolicy.RENAME)
    .limits(ExtractLimits.builder().maxOutputBytes(30L << 30)
        .maxDecodedBytes(80L << 30).maxWorkingBytes(80L << 30)
        .timeout(Duration.ofMinutes(60)).build())
    .execute();
```

Use `client.get("/export").download().to(source).extractTo(output)` to start the
same builder with a deferred download. Download alone ends in `execute()` returning
a byte count. Both existing `downloadTo` overloads remain immediate. A caller-owned
output stream stays open. Create the download parent first. A successful download
replaces the requested local root, even when subsequent extraction fails. Choose a
dedicated path. The extraction conflict policy applies only to extracted files.
A failed extraction never repeats a completed HTTP call. Retry with `Archives.open`.

Each request and builder belongs to one caller. Do not mutate them during execution.
Every execution has its own streams, journal, limits and ledger. Stateless codecs may
be shared. No worker pool is created. Independent jobs can run simultaneously on
disjoint trees. Serialize overlapping sources and destinations and budget aggregate
disk, memory and CPU in the calling application.

## Selection and names

- The default is one layer, preserving the source and tree. `recursive()` uses the
  configured safety depth. `recursive(n)` can lower it. The root counts as one.
  `once()` resets recursion. A TGZ, TXZ or TBZ2 yields a TAR in one layer.
- With recursion, `dep/data.zip` expands into `dep/data/`. A single-stream suffix
  is removed, or `.out` is appended for an unknown suffix. Header filenames are
  ignored. `flatten()` keeps only leaf names. Empty directories are retained in
  tree mode. Hidden and empty files are included. Empty archives can succeed.
  No source timestamps, executable bits or privileged permissions are restored.
- Detection uses bounded signatures, ZIP directory checks and a TAR extension
  fallback. `format(ArchiveFormat.SEVEN_Z)` asserts the root type and checks the
  provider before HTTP. Auto-detection needs downloaded bytes. A missing decoder
  fails when expansion is required. Unknown ordinary nested files are kept.
  Unsupported roots and invalid recognized archive candidates can fail.
- Common Office, JAR and other ZIP containers are protected by suffix or markers.
  A protected root requires `expandContainers()`. Use `zipCharset(charset)` for
  legacy ZIP names. JDK ZIP supports stored and deflated data with CRC and size
  checks. GZIP uses JDK trailer verification and concatenated-member behavior,
  including its tolerance of some trailing garbage. No encryption, RAR or split volumes.
- ZIP/GZIP codecs are fixed. For optional formats, `register(codec)` overrides
  discovered providers. Duplicate explicit registrations and conflicting discovered
  providers fail. `classLoader(loader)` overrides the thread context loader.
  Keep ServiceLoader metadata when packaging. Only install trusted code. The SPI
  receives an input path and must stream regular entries into the supplied sink.

## Retention, accounting and failure

| Setting | Default | Scope |
| --- | --- | --- |
| maxOutputBytes | 20 GiB | Surviving outputs across all levels, inclusive |
| maxDecodedBytes | 50 GiB | Payload decoded across entries, even if subsequently discarded |
| maxWorkingBytes | 50 GiB | Live logical bytes in staged files, backups and a root downloaded by this execution |
| maxDepth / maxEntries | 10 / 10,000 | Root included for depth, directories and empty entries included for count |
| maxPathLength | 4,096 | Characters in entry names and resolved output paths |
| maxMetadataBytes | 16 MiB | Path accounting across the job and per-index ZIP guard |
| maxDecoderMemoryKiB | 131,072 | Per decoder where supported, including XZ and 7Z |
| timeout | 30 minutes | Cooperative extraction deadline, independent of the request timeout |
| maxRatio / reserveBytes | 0 / 0 | Optional integer decoded-to-root ratio and free-space reserve, disabled at zero |

All sizes are logical bytes. There is no separate 20 GiB per-file cap.
Raising output limits may require raising both other byte budgets. Depth is capped at
64. A local root is excluded. A downloaded root counts toward working space until
commit, and never toward output or decoder work. Private staging copies do not
count as final output. Ambiguous members and replaceable outputs are reconciled
before publication. Immediate terminal writes are checked as they stream.

| Policy | Effect |
| --- | --- |
| DeletePolicy.NONE | Keep the root and count expanded nested sources as outputs |
| ROOT_ONLY | Delete the root after success and retain expanded nested archives |
| ALL or deleteSource() | Delete the root after success and discard expanded nested sources |
| DepthLimitPolicy.KEEP | Default. Retain unexpanded archives as output, return INCOMPLETE and preserve the root |
| FAIL at depth | Abort before publication |
| ConflictPolicy.FAIL | Default. Abort on duplicate or existing file |
| SKIP | Keep the first or existing file. Skipped bytes consume decoder work only after temporary storage is released |
| OVERWRITE | Last output wins. Charge only that replacement to the output limit |
| RENAME | Count each distinct name, using suffixes such as data_1.csv |

Protected documents and unexpanded archives survive deletion. Retention can significantly
increase the output size. Case or Unicode spelling ambiguities, file/directory collisions,
unsafe path components, special entries, links and source collisions can be rejected
regardless of conflict policy. Work is limited to files created in the operation.

## Commit boundary and observations

A private staging area under the nearest existing output ancestor holds payloads.
A new tree is moved as a unit when possible. Existing trees use individual moves
and temporary backups. Before commit, failures trigger best-effort reverse rollback
of journaled paths and backup restoration. No recursive deletion of the caller's
tree is attempted. An uncertain identity or a failed restore can leave files behind.
Check `ArchiveException.kind`, `phase`, `root`, `getRecoveryPaths()` and suppressed
failures. Network/authentication errors retain the usual `ApiException` contract.
Treat paths, member names and underlying exception details as sensitive.

`onProgress` reports DOWNLOAD, EXTRACT, PUBLISH and CLEANUP on the calling thread.
Snapshots include provisional output, decoded and working bytes, counts and the
most recent member. Transfer totals may be unknown. Updates are throttled during
copies, with additional phase events. Request progress remains independent.
Use `cancellation(() -> ...)` with a check that throws a runtime exception.
Request cancellation applies during both phases. Thread interruption is preserved.
Throwing from progress before commit aborts. After the last publication check, root
deletion errors and callback failures become warnings. `onFileExtracted` runs for
each committed file including retained archives, before returning the result.

Results list ordinary files and retained archive paths separately. The root path is
historical if deleted. Archive, deletion and skip descriptors use `!/` for nesting.
Renames map final paths to original descriptors. Listing follows depth-first selection
order, with replacements retaining the first destination slot. Check both status
and warnings, including on INCOMPLETE. A COMPLETE_WITH_WARNINGS result is committed.

The caller must control the filesystem tree exclusively. Path and identity checks
cannot eliminate races on all providers. Multi-file publication into existing
directories is visible incrementally. Process crashes and power loss can leave
partial changes. Space checks are advisory and the filesystem can still fill.
Codecs may buffer headers or dictionaries and block inside I/O. Limits do not
bound all metadata allocations, CPU or process memory. Use a separate process
with OS quotas for strongly untrusted input.

## Download CSV files and import with RowBind

This application example requires [RowBind](https://github.com/Doc-Weave-Kit/RowBind)
in the consuming project. ApiBridge has no RowBind dependency. Use a fresh, private
job directory. Keep the root for import retries. Database transaction boundaries
and deduplication belong to the application.

```java
import io.github.chrislee0.rowbind.RowBind;
import io.github.docweavekit.apibridge.ApiClient;
import io.github.docweavekit.apibridge.archive.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

class ImportCsv {
    public static class User {
        public long id;
        public String name;
    }

    static long run(ApiClient client, Path job, Consumer<List<User>> save) throws IOException {
        ExtractResult result = client.get("/export").download().to(job.resolve("users.zip"))
            .extractTo(job.resolve("csv")).recursive().flatten()
            .onDepthLimit(DepthLimitPolicy.FAIL).execute();
        if (result.getStatus() != ExtractResult.Status.COMPLETE) {
            throw new IOException("Inspect extraction warnings before importing");
        }
        long rows = 0;
        for (Path csv : result.getFiles()) {
            if (csv.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                rows += RowBind.read(csv, User.class).map("id", "User ID", "ID")
                        .map("name", "Name").saveBatches(5000, save::accept);
            }
        }
        return rows;
    }
}
```
