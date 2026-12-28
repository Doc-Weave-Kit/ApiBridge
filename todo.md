# ApiBridge — Development TODO

## P1 — Download and archive extraction

See progress.md for verified increments.

### 1. Public API and compatibility

- [ ] Add a deferred `request.download()` builder with `to(Path)`, optional extraction configuration and a terminal execution method. All options are configured before network I/O. A download-only builder may return a DownloadResult; use a distinct typed extraction builder after `extractTo(Path)` so its `execute()` returns ExtractResult without unchecked casts.
- [ ] Support the following public usage (proposed API names; finalize consistently during implementation):

```java
// Existing API remains unchanged.
client.get("/export").downloadTo(Paths.get("report.zip"));

// Extract the outermost archive only; preserve paths and source by default.
ExtractResult once = client.get("/export")
    .download()
    .to(Paths.get("report.zip"))
    .extractTo(Paths.get("output"))
    .execute();

// Download, recursively extract, flatten, and remove source on success.
ExtractResult result = client.get("/export")
    .timeout(Duration.ofMinutes(30))
    .download()
    .to(Paths.get("report.zip"))
    .extractTo(Paths.get("output"))
    .recursive()
    .flatten()
    .deleteSource()
    .execute();

// Restrict archive nesting; root archive counts as depth 1.
ExtractResult limited = client.get("/export")
    .download()
    .to(Paths.get("report.zip"))
    .extractTo(Paths.get("output"))
    .recursive(3)
    .onDepthLimit(DepthLimitPolicy.KEEP)
    .onConflict(ConflictPolicy.FAIL)
    .deleteSource(DeletePolicy.ALL)
    .execute();

// Standalone local extraction, without an ApiClient.
ExtractResult local = Archives.open(Paths.get("report.7z"))
    .extractTo(Paths.get("output"))
    .recursive()
    .flatten()
    .deleteSource()
    .execute();
```

- [ ] Treat TAR+compression (e.g. tar.gz/tgz, tar.xz) as two layers by default: one-layer mode yields the TAR; recursive mode yields its entries. Normalize common shorthand suffixes. Document this explicitly, including depth accounting; an explicit compound-format convenience can be considered later rather than hiding recursion.

### 2. Module and dependency design

- [ ] Keep apibridge-core Java 8 and free of third-party runtime dependencies. Include the complete common archive engine, local Archives facade, download/extraction builders, options, results, security/path checks, staging/publication, recursion, flattening, cancellation, cleanup, and JDK ZIP/GZIP codecs directly in core. All formats that can be safely and practically implemented with standard JDK facilities should be built in; do not introduce a separate artifact merely to isolate dependency-free functionality. No archive-specific dependency is required for ZIP/GZIP, including recursively nested ZIP/GZIP.
- [ ] Add only apibridge-archive-commons for formats requiring external libraries: optional Apache Commons Compress and XZ for Java adapters for 7Z, TAR, BZIP2 and XZ (including composite formats through recursion). TAR is grouped here because the JDK has no standard TAR reader; do not reimplement TAR or compression algorithms simply to avoid a dependency. Depend directly on apibridge-core; no circular dependencies. Verify chosen library versions, Java 8 compatibility, supported methods, memory-limit APIs, transitive dependencies, licenses and known security advisories before pinning versions. Document unsupported compression/encryption methods.
- [ ] Recognize known optional formats even when their codecs are absent. For local input, raise an actionable unsupported-format/missing-extension error identifying the required artifact before extracting that archive. For downloads, fail before network I/O when an explicitly requested format requires an absent provider; otherwise inspect actual content after successful download (including nested entries) and retain the downloaded root on failure. Do not assume a filename extension alone establishes actual format. Missing optional codecs must not silently turn incomplete recursive extraction into success.
- [ ] Integrate Maven reactor/dependency management, public package names, extension service registration and build/distribution metadata. Test core alone (standalone ZIP/GZIP), HTTP transport plus core without any archive extension, and full deployment with commons adapters. Verify no commons-compress/XZ dependency is transitively introduced into core or existing transports. Test extension discovery under different classloaders, explicit registration, duplicate registrations and missing-extension errors.

### 3. Supported formats and recognition

- [ ] First release: built-in ZIP (.zip) and GZIP (.gz); optional extension for 7Z (.7z), TAR (.tar), BZIP2 (.bz2), XZ (.xz), and composite TAR+GZIP (.tar.gz, .tgz), TAR+XZ (.tar.xz, .txz), TAR+BZIP2 (.tar.bz2, .tbz2) via composition. Core alone can decompress the outer GZIP layer of TAR+GZIP to TAR, but recursive TAR extraction requires the extension. RAR, split volumes and archive creation are out of scope initially; encrypted archives/password support is deferred and must fail explicitly.
- [ ] Detect formats using bounded magic/signature probing plus format-specific validation and safe extension fallback where needed (TAR variants). Handle mismatches deterministically, avoid consuming bytes from a non-resettable stream, distinguish unsupported format from corrupt archive. Root extraction of unsupported input fails clearly; nested unknown ordinary files remain ordinary outputs; recognized but unsupported/corrupt archive candidates fail by default rather than silently claiming complete extraction.
- [ ] ZIP: use JDK ZipFile or an appropriate streaming implementation with charset configuration and integrity checks; verify CRC/declared size when available. Account for ZIP64 and reject unsupported methods cleanly. Assess symlink metadata limitations in the JDK; never create symlinks, and document or explicitly reject entries if classification cannot be safely performed. GZIP: stream with GZIPInputStream, validate trailer, support documented concatenated-member behavior; derive filename from safe archive basename, not untrusted header paths. 7Z: use seekable file/channel and sequential entry traversal, including solid archives, with decoder memory limits when supported. TAR: handle common PAX/GNU long names safely; reject links, devices, FIFOs and unsafe/sparse entries unless explicitly supported. Do not implement compression algorithms from scratch.


### 4. Extraction engine, paths and resource limits

- [ ] **Additional mandatory bomb defenses:** separate finite configurable safety limits for cumulative decoder output/work across all levels (suggested maxDecodedBytes = 50 GiB, including intermediate bytes), peak live temporary disk usage (maxWorkingBytes = 50 GiB, including operation-owned staging and rollback backups), maxDepth = 10, maxEntries = 10,000 (including directories and empty entries), maximum path length = 4096 characters, bounded entry/metadata sizes, decoder memory ceiling = 128 MiB where supported, and extraction timeout = 30 minutes (cooperative, configurable). Optional compression-ratio limit is disabled by default; high ratios can be legitimate for CSV/XML. Do not impose an independent fixed 20 GiB per-file cap that would defeat a caller raising maxOutputBytes; any separate entry limit must be explicitly configurable and documented. Document that raising the final-output limit may also require raising independent safety limits. Count actual bytes before writes with overflow-safe long arithmetic; maintain shared per-operation counters for all nested codecs, check cancellation and deadlines within copy loops, and bound decompressor allocations where supported. Distinguish quota violations from disk-full errors; handle available disk space/reserve and shared-filesystem races without promising guaranteed space. Document decoder-specific metadata/CPU/memory limitations, especially blocking reads and malicious headers. For strongly untrusted archives recommend isolated process/OS resource limits; no claim of total in-JVM protection.
- [ ] Expose distinct progress/result metrics: final output bytes, cumulative decoded bytes, live/peak working bytes. The root download is not charged as extracted output or decoder output; separately account for owned download/staging disk occupancy as appropriate to a shared disk budget. No implicit unmanaged threads. Consider an optional caller-provided shared resource budget for concurrent extraction tasks; per-task limits alone do not guarantee machine-wide safety.
- [ ] Use cancellation checks during download, probing, between entries, within copy loops, before publication and before source cleanup. Reuse request cancellation for both phases and offer local extraction cancellation. Preserve interrupt status and propagate cancellation consistently. Define commit point: cancellation before it aborts; after it report committed result and cleanup outcome rather than falsely reporting a rollback. No background work.
- [ ] Keep HTTP request timeout/retry semantics unchanged: request timeout applies to download, not implicitly extraction. Consider an explicit overall/extraction timeout, enforced cooperatively; document blocking codec/I/O limitations. A successful HTTP download must not be re-requested merely because extraction fails; retain root for local retry.


### 6. Results, progress and errors

- [ ] Support extraction callbacks `onFileExtracted(...)` and `onProgress(...)`, with explicit staging-vs-committed semantics: progress may describe staged work; file callback exposing final paths fires only after commit. Progress contains phase (download/extract/publish/cleanup), cumulative bytes, entry/file count, current archive/entry and depth; unknown totals represented explicitly, never fabricate percentages. Reuse existing download progress callback independently and throttle extraction progress; do not call user callbacks per byte. Define callback exceptions and cancellation semantics; post-commit callback errors cannot undo committed files.
- [ ] Add meaningful typed errors for invalid input, unsupported/corrupt formats, security/path rejection, conflict, resource limit, cancellation, I/O/publication, and cleanup failures. Preserve causal exceptions and stage, and provide retained root path plus recovery information where appropriate. Keep compatibility with ApiBridge's existing error conventions.
- [ ] Document per-execution state, thread safety and ownership: shared immutable engine/codec factories; fresh decoder/channel/context per execution; no global mutable task state. Concurrent jobs targeting separate directories are supported; concurrent writes to overlapping destinations must be serialized by caller or safely rejected/handled, not advertised as safe by default.


### 7. Verification and delivery

- [ ] Unit/integration fixtures: ZIP/GZIP/7Z/TAR/BZIP2/XZ, composite formats, nested ZIP containing multiple GZ CSV files, once vs recursive vs depth-limited, preserve paths vs flatten, local vs HTTP download, protected XLSX/DOCX/JAR, extensionless/mislabeled archives, empty files/archives, Unicode names, duplicate entries, all conflict policies, all delete policies, retained depth-limit files, deterministic output, invalid/truncated/CRC-failing archives, unsupported/encrypted methods, GZIP concatenation, 7z solid and ZIP64 cases as feasible.
- [ ] Security tests: traversal and absolute paths including Windows separators, flatten-mode traversal, source collision, existing symlink ancestors, archive link/special entries, duplicate normalized paths, quotas with unknown sizes, nested bombs, overflow, decoder memory constraints, cancellation mid-copy and pre-commit, disk-full/I/O and publication/rollback/cleanup failure injection. Verify root retention and preservation of unrelated files. Use controlled fixtures rather than actual huge bombs. Add mandatory scaled quota tests mirroring the 15/16/1/19.5/20.5 GiB example: once passes, recursive ALL fails, exact boundary passes, one byte over fails, caller override passes, nested retention policies count only surviving outputs, intermediate bytes are excluded from final quota but included in independent safety budgets, protected/retained files count, SKIP/RENAME/OVERWRITE semantics and unknown entry sizes. Test cleanup of earlier siblings and partially written files after limit failure, source retention, unrelated/pre-existing destination files untouched, rollback of overwritten targets, identity mismatch, cleanup failure reporting, and independent concurrent jobs. Test actual default 20 GiB constant and long/overflow arithmetic without allocating huge fixtures.
- [ ] Download integration: existing terminal APIs unchanged, auth refresh/retry and progress remain correct, HTTP error or cancelled download does not trigger extraction, extraction failure does not replay HTTP request, source file retained for retry, explicitly requested missing optional codec fails before network I/O where the required format is known; missing codec discovered during content detection fails after download while preserving the root. Run with supported transport modules where practical.
- [ ] Large-file benchmarks: generated CSV archives, including ZIP -> multiple GZ, under a constrained heap; measure download/extraction time, throughput, peak heap, staging disk consumption and cancellation responsiveness. Compare with raw JDK/Commons codec baseline; avoid speculative micro-optimizations. Record environment and actual measurements, not invented claims. Test concurrent independent jobs and bounded resource ownership.
- [ ] Run Maven reactor verification, Java 8 compatibility checks for core and archive-commons and Java 11+ transport integration. Verify license notices, dependency footprint, packaging and ServiceLoader metadata. Update English README, Chinese README, runnable examples, API docs, limitations, security defaults, module dependency examples and progress.md. Include the end-to-end download -> recursive flatten -> RowBind import example without making RowBind a dependency.
- [ ] Work in resumable, tested increments: (1) contracts and builder compatibility; (2) common secure engine and local ZIP/GZIP directly in core; (3) recursion/flatten/conflict/cleanup and publication; (4) optional commons adapters depending directly on core; (5) download integration; (6) verification, benchmarks and docs. Commit completed increments separately; update progress.md and remove completed TODO items only after verified. If a requirement needs design changes, record them explicitly. Do not expand scope into compression creation, FTP clients or generic workflow orchestration.


## P2 — Optional extensions
- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.
