# ApiBridge progress

Use the remaining checkboxes in [todo.md](todo.md) and the latest commit on main to resume. Numbers below refer to the original roadmap at 6d0ad96. Each checkpoint removes its own item. Run `mvn verify` on JDK 11+ from the root.

## Resume here · 2026-12-26

All P0, P1 and delivery items are complete. The two remaining P2 entries are conditional. Keep them open until representative workloads identify a specific need for concurrency controls, async execution or client certificates, or consumers request a declarative API. The [smoke benchmark](docs/benchmarks.md) does not establish these needs. Pin rotation already accepts multiple digests.

- Clean source export at 12505d01 passed Maven verification on JDK 11 with 26 tests and no skips. The seven core tests also passed on JDK 8. A loopback example is included in the 26.
- The implementation contains 2,624 production Java lines and 1,280 Java test, example and benchmark lines. No public artifact was deployed.
- Tests cover local HTTP and HTTPS. Production credentials, corporate proxies, Tomcat and Liberty have not been exercised. Total deadlines are cooperative. See [lifecycle](docs/lifecycle.md).
- Optional checksums, resumable downloads and an aggregate dependency bundle were omitted. Private trust anchors and SAN checks are supported. There is no unsafe TLS bypass.
- On resumption, review the current Git head and any local changes. For a new task, run the relevant tests, remove only the completed checkbox, append a checkpoint and commit them together.

## Checkpoints

- **01** Five Maven modules. Core has no runtime dependencies. Release targets 8 and 11. Next implement transport contracts.

- **02** Synchronous transport and response ownership contracts compiled with JDK 8. No framework or executor required. Next TLS.

- **11** Per-client TLS context uses platform trust plus explicit private anchors. Hostname validation delegated to adapters. JDK 8 compile passed.

- **12** Trust sources include PEM/DER streams, paths, KeyStore, password-protected stores and an exclusive SSLContext. JDK 8 isolation and invalid-input tests passed.

- **13** Require leaf validity and DNS/IP SAN with built-in trust. Optional rotating SPKI allowlist adds a check to chain validation. Compiled on 8.

- **14** Opted to omit unsafe trust and hostname bypasses. HTTPS by default, explicit HTTP opt-in, no automatic redirects and same-origin resolution. Compiled on 8.

- **15** JDK, Apache 4 and 5 factories share TLS policy, disable redirects, and reject TLS settings for borrowed transports. Compiled all three. Next auth primitives.

- **06** Nested paths, array indexes, strict placeholders, multiple header mappings and header validation. JDK 8 tests passed.

- **05** Paired header credentials, Basic, body/configuration suppliers and custom provider. JDK 8 login isolation test passed.

- **07** Expiry policies, explicit Instant parser, refresh exchange, rejection predicate and fallback only for rejected refresh. Network and TLS failures propagate. JDK 8 tests passed. Next exercise session races.

- **09** JDK 8 latch tests passed for 100 concurrent callers, failure fan-out, stale rejection, waiter interruption, invalidation and close. Next integrate requests.

- **04** Full fluent header login and typed extraction compiled with JDKs 8 and 11. Next verify actual request paths and replay.

- **08** JDK 11 lifecycle test passed for lazy, eager, refresh, manual invalidation and anonymous calls. Login does not inherit business headers.

- **17** JDK 11 tests passed for encoded path, repeated queries, omitted nulls, form body and forbidden origins.

- **18** Jackson nested generics, per-call extraction, missing/null/malformed/empty/204 and business rejection verified on JDK 11.

- **10** Verified one recovery, close-before-login, JSON expiry and no automatic POST, PATCH or stream replay. Non-replayable rejection evicts only the matching snapshot.

- **21** Opt-in bounded retries, jitter and Retry-After within the shared budget. Tests passed for exhausted attempts, unsafe writes, long delays and TLS exclusion.

- **22** Four page strategies, lazy iterators, streams and batches. Guard tests passed for no prefetch, repeats, totals and cross-origin links.

- **23** Stream arrays, raw bodies, files and multipart with bounded copying. Verified partial cleanup, output ownership, progress, cancellation and limits. Optional resumable downloads and checksums deferred.

- **16** Real HTTP/HTTPS matrix on JDK 11 passed for three adapters with IPv4 loopback. Fixed CN fallback when a DNS host has only an IP SAN. Tests include CA, self-signed, expired, untrusted, wrong host, multiple anchors, bad pin, login and redirect leakage.

- **24** Allowlisted attempt events on start and release, with counts, timing and request ID. Login privacy and log-injection tests passed. No raw excerpts.

- **19** SPIs complete. Optional application TokenStore decorator has explicit per-origin coordination and eviction responsibilities. Shared stale-version test passed on 8.

- **28** Three 64 MiB JDK 11 benchmark processes completed. See docs/benchmarks.md for raw timings and methodology. Results do not establish a speedup or justify P2 features.

- **20** Typed failure tests passed for timeouts, interruption, ownership, close and login ID/status. Adapter limits and container shutdown are in docs/lifecycle.md.

- **27** All Maven modules passed on JDK 11, including deterministic clock refresh/fallback and a delayed HTTP 401 race. Core tests also passed on JDK 8. Next bilingual guides and final audit.

- **03** English and Simplified Chinese guides, Maven publication instructions, contributor guidance and a runnable loopback example. QuickstartTest passed and printed Chris.

- **29** Final clean build, Java 8 core run, Markdown link check and per-item commit audit passed. See the resume section for remaining conditions.
