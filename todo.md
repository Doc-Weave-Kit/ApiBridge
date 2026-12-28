# ApiBridge — Development TODO

## P1 — Download and archive extraction

See progress.md for verified increments.

### 6. Results, progress and errors

- [ ] Document per-execution state, thread safety and ownership: shared immutable engine/codec factories; fresh decoder/channel/context per execution; no global mutable task state. Concurrent jobs targeting separate directories are supported; concurrent writes to overlapping destinations must be serialized by caller or safely rejected/handled, not advertised as safe by default.


### 7. Verification and delivery

- [ ] Run Maven reactor verification, Java 8 compatibility checks for core and archive-commons and Java 11+ transport integration. Verify license notices, dependency footprint, packaging and ServiceLoader metadata. Update English README, Chinese README, runnable examples, API docs, limitations, security defaults, module dependency examples and progress.md. Include the end-to-end download -> recursive flatten -> RowBind import example without making RowBind a dependency.
- [ ] Work in resumable, tested increments: (1) contracts and builder compatibility; (2) common secure engine and local ZIP/GZIP directly in core; (3) recursion/flatten/conflict/cleanup and publication; (4) optional commons adapters depending directly on core; (5) download integration; (6) verification, benchmarks and docs. Commit completed increments separately; update progress.md and remove completed TODO items only after verified. If a requirement needs design changes, record them explicitly. Do not expand scope into compression creation, FTP clients or generic workflow orchestration.


## P2 — Optional extensions
- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.
