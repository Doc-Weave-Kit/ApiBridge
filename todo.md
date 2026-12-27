# ApiBridge — Development TODO

## P1 — Download and archive extraction

Goal: extend the existing synchronous, streaming HTTP download workflow with optional, independently reusable archive extraction. Target Java 8 for core and archive modules. Preserve existing authentication, TLS, retry, cancellation, and download behavior. No implementation has been completed for this section yet.

### 1. Public API and compatibility

- [ ] Preserve the existing terminal `request.downloadTo(Path)` and `downloadTo(OutputStream)` semantics, signatures, staging, and stream ownership. Do not silently turn either into a deferred operation.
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

- [ ] Default mode: one archive layer; preserve directory hierarchy; keep root source; fail on name collision; do not expand document/application ZIP containers; enforce finite resource limits.
- [ ] `recursive()` enables nested extraction up to configured safety depth; never means unlimited. `recursive(int maxDepth)` sets a positive maximum depth (root = 1); validate before execution. Optional explicit `once()` resets to single-layer mode.
- [ ] `flatten()` drops archive directory hierarchy and intermediate archive paths from final output, not filename extensions of normal files. Without flattening, nested archives expand under a deterministic, documented subdirectory based on their relative path and archive basename (single-stream compression simply removes the compression suffix). Never scan or extract unrelated files already present in the destination.
- [ ] Treat TAR+compression (e.g. tar.gz/tgz, tar.xz) as two layers by default: one-layer mode yields the TAR; recursive mode yields its entries. Normalize common shorthand suffixes. Document this explicitly, including depth accounting; an explicit compound-format convenience can be considered later rather than hiding recursion.
- [ ] Add conflict policies FAIL (default), OVERWRITE, SKIP, RENAME. RENAME uses deterministic suffixes (data_1.csv, data_2.csv), preserving extension; check staged and existing targets. Report skipped/renamed/replaced files. Do not overwrite the root source, intermediate working files, directories, or links. Detect duplicate archive entries, case-insensitive filesystem collisions and file/directory conflicts. Do not silently drop data.
- [ ] Add depth-limit policies KEEP (retain and report the unexpanded archive as an output) and FAIL. A result with retained archives is explicitly incomplete, not reported as fully recursively extracted. With KEEP, do not automatically delete root on partial recursive extraction; document the interaction with delete policy. Single-layer mode is a successful intentional mode.
- [ ] Provide immutable ExtractLimits builder and validated options; builders are per-operation, not concurrently mutable. Avoid new unmanaged threads or executor pools.

### 2. Module and dependency design

- [ ] Keep apibridge-core Java 8 and free of third-party runtime dependencies. To retain the proposed fluent API, put only dependency-neutral download/extraction contracts, options, results and provider SPI in core; keep decoder/engine implementation outside core. Resolve the extraction provider only when requested, with deterministic ServiceLoader discovery and an explicit provider override for container/classloader environments. Fail early with an actionable missing-provider error before starting HTTP download. No implicit global mutable provider registry.
- [ ] Add apibridge-archive: common archive engine, local Archives facade, JDK ZIP and GZIP codecs, and extension SPI. Depend on core; no additional third-party runtime dependency. Ensure the local facade does not require an HTTP client or transport.
- [ ] Add apibridge-archive-commons: optional Apache Commons Compress and XZ for Java adapters for 7Z, TAR, BZIP2 and XZ (including composite formats through recursion). Depend on apibridge-archive; no circular dependencies. Verify chosen library versions, Java 8 compatibility, supported methods, memory-limit APIs, transitive dependencies, licenses and known security advisories before pinning versions. Document any unsupported compression/encryption methods rather than implying universal 7z support.
- [ ] Integrate Maven reactor/dependency management, public package names, service registration and build/distribution metadata. Test core/HTTP-only deployment without archive artifacts; ZIP/GZIP-only deployment; and full deployment with commons adapters. Test service loading under different classloaders, explicit registration, and missing/duplicate provider errors.
- [ ] Implement independent ArchiveExtractor/ArchiveCodec SPI with format probing, sequential/random-access extraction and entry metadata (name, type, size if known, compressed size if known). Engine alone owns path resolution, conflict checks, output streams, counters, cancellation and deletion; codecs must not bypass it with arbitrary filesystem writes.

### 3. Supported formats and recognition

- [ ] First release: ZIP (.zip), GZIP (.gz), 7Z (.7z), TAR (.tar), TAR+GZIP (.tar.gz, .tgz), BZIP2 (.bz2), XZ (.xz), TAR+XZ (.tar.xz, .txz), and TAR+BZIP2 (.tar.bz2, .tbz2) via composition. RAR, split volumes and archive creation are out of scope initially; encrypted archives/password support is deferred and must fail explicitly.
- [ ] Detect formats using bounded magic/signature probing plus format-specific validation and safe extension fallback where needed (TAR variants). Handle mismatches deterministically, avoid consuming bytes from a non-resettable stream, distinguish unsupported format from corrupt archive. Root extraction of unsupported input fails clearly; nested unknown ordinary files remain ordinary outputs; recognized but unsupported/corrupt archive candidates fail by default rather than silently claiming complete extraction.
- [ ] Protect ZIP-based ordinary files (XLSX, DOCX, PPTX, JAR, WAR, EPUB, ODF, etc.) from automatic expansion; use extension plus bounded container markers where appropriate, not raw ZIP magic alone. Default protected nested files are terminal outputs. Provide a deliberate opt-in policy for additional formats/protected containers if needed.
- [ ] ZIP: use JDK ZipFile or an appropriate streaming implementation with charset configuration and integrity checks; verify CRC/declared size when available. Account for ZIP64 and reject unsupported methods cleanly. Assess symlink metadata limitations in the JDK; never create symlinks, and document or explicitly reject entries if classification cannot be safely performed. GZIP: stream with GZIPInputStream, validate trailer, support documented concatenated-member behavior; derive filename from safe archive basename, not untrusted header paths. 7Z: use seekable file/channel and sequential entry traversal, including solid archives, with decoder memory limits when supported. TAR: handle common PAX/GNU long names safely; reject links, devices, FIFOs and unsafe/sparse entries unless explicitly supported. Do not implement compression algorithms from scratch.

### 4. Extraction engine, paths and resource limits

- [ ] Use bounded buffers and streaming writes; never materialize complete compressed or decompressed files in heap. Only stage to disk for transaction-like publication, nested archive probing/random access or format requirements. Depth-first traversal; avoid building all nested payloads in memory. Document decoder-specific memory use (e.g. 7z dictionaries), metadata memory use, and disk-space trade-offs.
- [ ] Create unique private work/staging directories for each operation. Only traverse files produced by the current operation. Maintain provenance from root through nested archives; use deterministic entry ordering and naming. Enforce all quotas centrally across the entire recursion, including bytes written to intermediate files, not merely final outputs.
- [ ] Reject path traversal (Zip Slip), absolute paths, drive-relative/UNC paths, NUL, traversal segments, unsafe separators and platform-reserved names. Validate original entry path even in flatten mode; normalize safely and verify containment. Reject archive symlinks, hardlinks, devices, and unsafe existing destination symlink ancestors; do not follow links. Account for destination races (use secure directory operations when available, fail closed or document exclusive destination ownership); never claim race-proof protection on unsupported filesystems.
- [ ] Implement finite default maxDepth, maxEntries/maxFiles, maxSingleEntryBytes, maxExtractedBytes, maxWorkingBytes, optional maxCompressionRatio, and decoder memory ceiling. Suggested starting configurable defaults: depth 10, 10,000 entries, 50 GiB cumulative extracted bytes; define all remaining defaults explicitly and document how to tune for GB-scale enterprise exports. Use long arithmetic with overflow-safe checks; count actual streamed bytes; enforce before writes and at boundaries. Ratio is supplementary and may be unavailable per entry; do not rely on attacker-controlled metadata. Bound entry names and metadata; document any codec metadata limitations. Cleanly distinguish quota violations from disk-full errors.
- [ ] Validate source/destination paths and options before side effects; reject source collisions or output inside source file, and do not touch pre-existing unrelated destination files. Define handling of empty directories, empty archives, duplicate entries, hidden files and timestamps; do not restore privileged permissions or executable bits by default.
- [ ] Use cancellation checks during download, probing, between entries, within copy loops, before publication and before source cleanup. Reuse request cancellation for both phases and offer local extraction cancellation. Preserve interrupt status and propagate cancellation consistently. Define commit point: cancellation before it aborts; after it report committed result and cleanup outcome rather than falsely reporting a rollback. No background work.
- [ ] Keep HTTP request timeout/retry semantics unchanged: request timeout applies to download, not implicitly extraction. Consider an explicit overall/extraction timeout, enforced cooperatively; document blocking codec/I/O limitations. A successful HTTP download must not be re-requested merely because extraction fails; retain root for local retry.

### 5. Publication, conflict handling and source cleanup

- [ ] Extract and validate all required entries into private staging before final publication. Preflight conflicts against existing targets, then recheck at publish time. Use same-filesystem staging and atomic individual moves where supported. For a new output directory, prefer an atomic directory move when possible. For an existing directory, do not promise atomic multi-file commits: implement a rollback journal for newly created files and backups of overwritten files, with explicit reporting of any rollback failure and recovery paths. Document crash-consistency limitations; never silently destroy existing files.
- [ ] On malformed archive, conflict failure, I/O error, exhausted quota or cancellation before commit, preserve the downloaded/local root archive; clean only operation-owned work files. Ensure no normal final files are published on pre-publication failure. After failed publication, best-effort rollback and report residue; keep backups if needed for recovery. Never recursively delete caller-supplied output directories.
- [ ] Implement DeletePolicy.NONE (default), ROOT_ONLY, ALL; `deleteSource()` = ALL. NONE keeps the root and, where recursive extraction expanded nested sources, retains those nested archives as explicit outputs (subject to path/conflict rules); ROOT_ONLY deletes only root after successful publication and retains expanded nested archives; ALL removes root and expanded nested archives. Unexpanded retained archives and protected terminal files are never deleted. Document that retaining nested archive files may materially increase disk usage. Private intermediate scratch copies are not user sources and are always eligible for cleanup.
- [ ] Only delete original root after the requested extraction fully succeeds, all final outputs are committed and cancellation is checked at the commit boundary. Do not delete root on partial recursive results or failed source identity validation. For downloaded files, distinguish successful download followed by failed extraction. For caller-owned local archives, deletion requires explicit opt-in; verify identity/path before deleting and avoid deleting a replaced source. Report source deletion failure separately from extraction success; never misrepresent an already committed result.
- [ ] Source/target file paths in logs must follow existing ApiBridge sensitive-data policy. No credentials, response payloads or raw sensitive exception details in automatic logs.

### 6. Results, progress and errors

- [ ] Immutable ExtractResult: getFiles() (final ordinary files), getExtractedArchives() (provenance/metadata, not necessarily paths that still exist), getDeletedSources(), getRetainedArchives(), getSkippedFiles(), getRenamedFiles(), getTotalBytes() (define cumulative extracted bytes), getOutputBytes(), getElapsedMillis(), completion status, download metadata/root path where applicable, and cleanup/publication warnings. Distinguish complete extraction, incomplete depth-limited output, and successful extraction with cleanup warnings. Use Path for existing outputs and immutable descriptors for virtual/deleted entries; no dangling paths advertised as usable files. Define ordering and collision result semantics.
- [ ] Support extraction callbacks `onFileExtracted(...)` and `onProgress(...)`, with explicit staging-vs-committed semantics: progress may describe staged work; file callback exposing final paths fires only after commit. Progress contains phase (download/extract/publish/cleanup), cumulative bytes, entry/file count, current archive/entry and depth; unknown totals represented explicitly, never fabricate percentages. Reuse existing download progress callback independently and throttle extraction progress; do not call user callbacks per byte. Define callback exceptions and cancellation semantics; post-commit callback errors cannot undo committed files.
- [ ] Add meaningful typed errors for invalid input, unsupported/corrupt formats, security/path rejection, conflict, resource limit, cancellation, I/O/publication, and cleanup failures. Preserve causal exceptions and stage, and provide retained root path plus recovery information where appropriate. Keep compatibility with ApiBridge's existing error conventions.
- [ ] Document per-execution state, thread safety and ownership: shared immutable engine/codec factories; fresh decoder/channel/context per execution; no global mutable task state. Concurrent jobs targeting separate directories are supported; concurrent writes to overlapping destinations must be serialized by caller or safely rejected/handled, not advertised as safe by default.

### 7. Verification and delivery

- [ ] Unit/integration fixtures: ZIP/GZIP/7Z/TAR/BZIP2/XZ, composite formats, nested ZIP containing multiple GZ CSV files, once vs recursive vs depth-limited, preserve paths vs flatten, local vs HTTP download, protected XLSX/DOCX/JAR, extensionless/mislabeled archives, empty files/archives, Unicode names, duplicate entries, all conflict policies, all delete policies, retained depth-limit files, deterministic output, invalid/truncated/CRC-failing archives, unsupported/encrypted methods, GZIP concatenation, 7z solid and ZIP64 cases as feasible.
- [ ] Security tests: traversal and absolute paths including Windows separators, flatten-mode traversal, source collision, existing symlink ancestors, archive link/special entries, duplicate normalized paths, quotas with unknown sizes, nested bombs, overflow, decoder memory constraints, cancellation mid-copy and pre-commit, disk-full/I/O and publication/rollback/cleanup failure injection. Verify root retention and preservation of unrelated files. Use controlled fixtures rather than actual huge bombs.
- [ ] Download integration: existing terminal APIs unchanged, auth refresh/retry and progress remain correct, HTTP error or cancelled download does not trigger extraction, extraction failure does not replay HTTP request, source file retained for retry, missing optional provider fails before network I/O. Run with supported transport modules where practical.
- [ ] Large-file benchmarks: generated CSV archives, including ZIP -> multiple GZ, under a constrained heap; measure download/extraction time, throughput, peak heap, staging disk consumption and cancellation responsiveness. Compare with raw JDK/Commons codec baseline; avoid speculative micro-optimizations. Record environment and actual measurements, not invented claims. Test concurrent independent jobs and bounded resource ownership.
- [ ] Run Maven reactor verification, Java 8 compatibility checks for core/archive/commons and Java 11+ transport integration. Verify license notices, dependency footprint, packaging and ServiceLoader metadata. Update English README, Chinese README, runnable examples, API docs, limitations, security defaults, module dependency examples and progress.md. Include the end-to-end download -> recursive flatten -> RowBind import example without making RowBind a dependency.
- [ ] Work in resumable, tested increments: (1) contracts and builder compatibility; (2) common secure engine and local ZIP/GZIP; (3) recursion/flatten/conflict/cleanup and publication; (4) commons adapters; (5) download integration; (6) verification, benchmarks and docs. Commit completed increments separately; update progress.md and remove completed TODO items only after verified. If a requirement needs design changes, record them explicitly. Do not expand scope into compression creation, FTP clients or generic workflow orchestration.

## P2 — Optional extensions
- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.
