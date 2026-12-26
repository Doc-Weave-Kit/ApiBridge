# ApiBridge — Development TODO

## 0. Scope and architecture
- [ ] Java 8 compatible core, Java 11+ transport in separate module. Maven modules: apibridge-core, apibridge-httpclient4, apibridge-httpclient5, apibridge-jdk11, apibridge-jackson; optional convenience bundle. Core zero third-party dependencies; use existing HTTP transports and Jackson, never reimplement TLS, connection pooling or JSON.
- [ ] Independent of Spring, RowBind, SheetWeave and PdfWeave; optional integration only. Synchronous caller-thread execution by default; no internal scheduler or unmanaged background thread. Explicit ownership of transport/executor; close only owned resources. Support Tomcat, Liberty and standalone execution.
- [ ] Fluent API for high-frequency operations and SPI for unusual cases. Immutable thread-safe client configuration; request builders are request-local and not shared. English/Chinese README, AI guidance, runnable examples, Maven publication instructions. Breaking API changes allowed before initial release.

## P0 — Header-based login (primary use case)
- [ ] First-class concise API (proposed names, refine during implementation):
```java
ApiClient client = ApiBridge.builder()
    .baseUrl("https://example.com")
    .transport(transport)
    .jsonCodec(jacksonCodec)
    .auth(login("/api/login")
        .credentialsHeaders("username", "password",
            () -> credentials(secretStore.username(), secretStore.password()))
        .tokenPath("data.token")
        .tokenHeader("Authorization", "Bearer %s")
        .build())
    .build();

User user = client.get("/users/{id}")
    .path("id", 1001)
    .extract("data")
    .as(User.class);
```
- [ ] POST default login method, no body unless configured; other HTTP methods configurable. Arbitrary credential header names, credentials supplier evaluated only on login/refresh, paired values read atomically. Convenience overloads for arbitrary login headers and suppliers, JSON/form body, HTTP Basic, custom AuthenticationProvider, custom login request/response extractor. Credentials must never leak into business requests.
- [ ] tokenPath: nested JSON fields and array indices, documented syntax. tokenHeader(name): raw token; tokenHeader(name, format): Bearer/custom prefix with exactly one validated placeholder. Allow multiple explicitly mapped token headers. Reject empty token and invalid header values/CRLF. No executable expressions in path.
- [ ] Optional expiresInPath (seconds default, configurable units), expiresAtPath with explicit parser/time zone, fixed TTL, refreshAhead and injectable Clock. Unknown expiry: cache until authentication rejection or manual invalidation. Do not assume JWT. Optional refresh endpoint/refresh token; configurable fallback to login. Login success checks HTTP and business JSON codes. Default 401 triggers auth recovery; 403 not default; custom status/body predicates supported. Network timeout is not token expiry.
- [ ] Lazy login, authenticate(), invalidateToken(), refresh(), unauthenticated request override; fixed token/API key/Basic auth strategies. Login bypasses business auth/recovery pipeline to prevent recursion. Clients/accounts isolated.
- [ ] Single-flight refresh: immutable token snapshot with generation, atomic publication, one login per client/session key, share result or failure. Stale 401 cannot invalidate newer token. Recheck expiry before refresh; no lock held over network I/O or external callbacks. Bounded interruptible wait, cancellation, failure cooldown, always resolve waiters on failure/close; cancelled waiter does not cancel shared login. Document leader cancellation and invalidation semantics. No publication after close/invalidation; test races. Proactive refresh on demand, no background scheduler.
- [ ] At most one auth recovery/replay by default. Replay only if body repeatable and operation safe/idempotent under policy. POST/PATCH require explicit opt-in or server-supported idempotency contract. Close old response first. Never replay a non-repeatable stream automatically. Total deadline across login, waits, attempts and backoff.

## P0 — HTTPS / TLS trust configuration
- [ ] Default: normal platform trust store and hostname verification, no global JVM changes. Support corporate private CA and self-signed peer certificates per client, with explicit trust policy. Proposed API:
```java
ApiClient client = ApiBridge.builder()
    .baseUrl("https://internal.example.com")
    .tls(tls()
        .trustCertificate(Paths.get("certs/internal-ca.pem")))
    .auth(login("/login")
        .credentialsHeaders("username", "password", credentialSupplier)
        .tokenPath("data.token")
        .tokenHeader("X-Auth-Token"))
    .build();
```
- [ ] Convenience trustCertificate(Path), trustCertificate(InputStream), trustCertificates(...), trustStore(Path, type, passwordSupplier), trustStore(KeyStore), custom SSLContext. PEM/DER X.509 certificates, multiple certs, JKS/PKCS12. Explicit additive platform + custom trust (default for custom CA) versus custom-only mode. Build SSLContext once per client; support separate trust policies for distinct clients. Do not mutate JVM-wide trust store, SSLContext defaults or system properties. Validate trust material at build time; close owned inputs and clearly document caller-owned streams.
- [ ] Hostname verification stays enabled for private/self-signed certs; require valid SAN matching host. Optional explicit certificate/SPKI SHA-256 pinning with rotation support, not a replacement for normal validation by default. Never auto-trust a certificate downloaded from an unverified server on first use. No silent fallback to insecure mode.
- [ ] Explicit development-only escape hatch trustAllCertificates() (disables certificate-chain trust verification; hostname verification remains enabled) and separately named disableHostnameVerification() (dangerous). Require explicit opt-in, prominent documentation/warning without secrets; secure defaults, never automatically enable either or infer from environment. Consider omitting unsafe options if not necessary; prefer importing peer CA/certificate for production. HTTPS default for credential-bearing endpoints; reject HTTPS-to-HTTP downgrade and prevent credentials/tokens forwarding on cross-origin redirects. Login and business transport use the same TLS policy unless explicitly separate.
- [ ] TLS settings applied consistently by HttpClient 4/5 and JDK 11 adapters. Externally supplied transport must declare/own TLS configuration or reject incompatible builder options; never silently ignore them. Preserve hostname checks for custom SSLContext. Optional mTLS keyStore/keyManager support later (P2). Use supported secure protocol defaults, no blanket legacy protocol enablement.
- [ ] Test trusted CA, self-signed trusted cert, untrusted cert, wrong hostname, expired cert, multiple trust anchors, custom-only/additive, redirect leakage, TLS handshake failure, adapter parity and isolation. Clearly distinguish SSLHandshakeException / certificate validation from auth failure and retry policy.

## P0 — Request pipeline and JSON
- [ ] GET/POST/PUT/PATCH/DELETE/HEAD, path template expansion, encoded query parameters (multi-value, null policy), per-client/request headers, content negotiation, JSON/form/raw bytes/string/stream bodies. Request-scoped timeout overrides. Restrict absolute URLs/cross-origin credential forwarding by default; secure redirect policy.
- [ ] as(Class), as(TypeRef) for nested generics, asList(Class), asMap, asString, asBytes, asVoid; extract("data.records") for nested payload. Global success predicate/extract path with per-request override; differentiate absent path, null, empty body and malformed JSON. Handle 204 explicitly. Optional raw response metadata/status/headers. Caller-supplied Jackson ObjectMapper; avoid unsafe polymorphic default typing. Never buffer arbitrary response without configurable limit.
- [ ] HttpTransport, AuthenticationProvider, TokenStore (optional external store with explicit concurrency semantics), JsonCodec, RetryPolicy, RequestInterceptor, ResponseInterceptor, PaginationStrategy, CancellationCheck (void no-arg callback), typed response/error abstractions. Keep SPI minimal and avoid leaking Apache/Jackson types into core.
- [ ] Typed errors: transport/connect/read timeout, TLS, HTTP status, auth, business response, JSON mapping, cancellation, retry exhaustion. Retain cause/status/request ID and bounded redacted response excerpts. Connect/read/pool-acquisition and total deadline controls; document adapter limitations. Release every response/stream on success, exception, retry and cancellation; use try-with-resources for streaming. Close semantics and interrupt propagation; no deadlocks on container stop.

## P1 — Retry, pagination, streaming and observability
- [ ] Retry policy: bounded attempts, exponential backoff+jitter, Retry-After, configurable 429/selected transient 5xx and transport failures; honor total deadline/cancellation. Default conservative safe methods only, avoid retry storms and duplicate writes. Separate auth recovery budget. Interruptible delays.
- [ ] Lazy pagination: page number, offset, cursor, next URL; configurable page size, start index, records/total/next paths, custom stop predicate; detect repeated cursors/no progress, max pages/records, empty-page handling, cross-origin next URL validation. Iterator/Iterable/AutoCloseable Stream and batch callbacks; sequential bounded memory, no implicit parallelism or prefetch. Example:
```java
try (Stream<User> users = client.get("/users")
        .paginate(pageNumber("page", 1), pageSize("size", 1000),
                  recordsPath("data.records"), totalPath("data.total"))
        .stream(User.class)) {
    users.forEach(this::process);
}
```
- [ ] Streaming JSON arrays via codec, large file download to Path/OutputStream/InputStream, upload file/stream and multipart, progress callbacks with unknown content length support, bounded buffers, cancellation, partial file cleanup or atomic move. Do not close caller-owned output by default. Validate response status before consuming. Optional checksum and resume with validated Range/ETag; no accidental full-memory buffering. Integrate with RowBind via ordinary streams/files/iterators, no hard dependency.
```java
client.get("/reports/export")
    .query("date", "2026-12-26")
    .onProgress((received, total) -> log.info("Downloaded: {}", received))
    .downloadTo(Paths.get("report.zip"));
```
- [ ] Structured logging/interceptors, request ID, latency, status, retry/auth counts, bytes transferred; pluggable logger/metrics, no mandatory logging framework. Redact Authorization, cookies, configured credential/token headers, sensitive query/body fields and exception excerpts by default. No credential/token logging even on login failures; sanitize debug output and prevent log injection.

## P2 — Optional extensions
- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.

## Verification / delivery
- [ ] Unit tests and local mock HTTP/HTTPS server tests for all adapters, auth status/body, concurrent 100 callers single login, stale-token race, login failure fan-out, interruption/close races, header redaction, retry idempotency, paging termination and stream cleanup; use deterministic Clock/latches, avoid sleep-only race tests.
- [ ] Benchmark pooled requests, auth cache fast path, pagination/streaming memory and concurrent refresh. Compare baseline native HttpClient/Jackson; do not claim performance gain without measurements. Test Java 8 core and JDK 11+ adapter; document runtime/transport differences and container lifecycle limitations.
- [ ] Stage commits: core/transport + TLS, auth/session, JSON/pipeline, retry/pagination, streaming/observability, docs and tests. Update TODO after each completed task and commit; remove completed tasks. Estimated P0/P1 original baseline 3,600–6,700 production LOC excluding tests/docs; TLS and expanded validation add scope, re-estimate after design. No code implemented by this planning commit.
