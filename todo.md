# ApiBridge — Development TODO

## P1 — Download and archive extraction

See progress.md for verified increments.

### 6. Results, progress and errors

- [ ] Document per-execution state, thread safety and ownership: shared immutable engine/codec factories; fresh decoder/channel/context per execution; no global mutable task state. Concurrent jobs targeting separate directories are supported; concurrent writes to overlapping destinations must be serialized by caller or safely rejected/handled, not advertised as safe by default.


### 7. Verification and delivery

- [ ] Unit/integration fixtures: ZIP/GZIP/7Z/TAR/BZIP2/XZ, composite formats, nested ZIP containing multiple GZ CSV files, once vs recursive vs depth-limited, preserve paths vs flatten, local vs HTTP download, protected XLSX/DOCX/JAR, extensionless/mislabeled archives, empty files/archives, Unicode names, duplicate entries, all conflict policies, all delete policies, retained depth-limit files, deterministic output, invalid/truncated/CRC-failing archives, unsupported/encrypted methods, GZIP concatenation, 7z solid and ZIP64 cases as feasible.
- [ ] Security tests: traversal and absolute paths including Windows separators, flatten-mode traversal, source collision, existing symlink ancestors, archive link/special entries, duplicate normalized paths, quotas with unknown sizes, nested bombs, overflow, decoder memory constraints, cancellation mid-copy and pre-commit, disk-full/I/O and publication/rollback/cleanup failure injection. Verify root retention and preservation of unrelated files. Use controlled fixtures rather than actual huge bombs. Add mandatory scaled quota tests mirroring the 15/16/1/19.5/20.5 GiB example: once passes, recursive ALL fails, exact boundary passes, one byte over fails, caller override passes, nested retention policies count only surviving outputs, intermediate bytes are excluded from final quota but included in independent safety budgets, protected/retained files count, SKIP/RENAME/OVERWRITE semantics and unknown entry sizes. Test cleanup of earlier siblings and partially written files after limit failure, source retention, unrelated/pre-existing destination files untouched, rollback of overwritten targets, identity mismatch, cleanup failure reporting, and independent concurrent jobs. Test actual default 20 GiB constant and long/overflow arithmetic without allocating huge fixtures.
- [ ] Large-file benchmarks: generated CSV archives, including ZIP -> multiple GZ, under a constrained heap; measure download/extraction time, throughput, peak heap, staging disk consumption and cancellation responsiveness. Compare with raw JDK/Commons codec baseline; avoid speculative micro-optimizations. Record environment and actual measurements, not invented claims. Test concurrent independent jobs and bounded resource ownership.
- [ ] Run Maven reactor verification, Java 8 compatibility checks for core and archive-commons and Java 11+ transport integration. Verify license notices, dependency footprint, packaging and ServiceLoader metadata. Update English README, Chinese README, runnable examples, API docs, limitations, security defaults, module dependency examples and progress.md. Include the end-to-end download -> recursive flatten -> RowBind import example without making RowBind a dependency.
- [ ] Work in resumable, tested increments: (1) contracts and builder compatibility; (2) common secure engine and local ZIP/GZIP directly in core; (3) recursion/flatten/conflict/cleanup and publication; (4) optional commons adapters depending directly on core; (5) download integration; (6) verification, benchmarks and docs. Commit completed increments separately; update progress.md and remove completed TODO items only after verified. If a requirement needs design changes, record them explicitly. Do not expand scope into compression creation, FTP clients or generic workflow orchestration.


## P2 — Optional extensions
- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.
