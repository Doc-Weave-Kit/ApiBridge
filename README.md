# ApiBridge

[简体中文](README.zh-CN.md) · [Runnable example](apibridge-jdk11/src/test/java/io/github/docweavekit/apibridge/QuickstartTest.java) · [Transport lifecycle](docs/lifecycle.md) · [Benchmarks](docs/benchmarks.md) · [Progress](progress.md)

ApiBridge is a synchronous Java client for services that exchange login headers for a token. Reuse one client per origin and account. Callers share a session and connection pool. Each call gets a fresh request builder.


## Download a custom source bundle

Open [Actions → Build JARs and standalone sources](https://github.com/Doc-Weave-Kit/ApiBridge/actions/workflows/build.yml), choose **Run workflow**, and select any of the five extension checkboxes. Core is always included. Download the artifact and extract `apibridge-custom-standalone-sources.zip`. Copy the Java package directories into `src/main/java`, and any `resources/` contents into `src/main/resources`. Provide the selected extensions' external dependencies yourself. Selecting JDK11 requires Java 11+; otherwise Java 8+ is supported. Selecting no extensions produces a core-only custom ZIP.

Manual runs also retain each module's standalone ZIP and all ordinary JARs. Push/tag builds produce only JARs and checksums. To package locally after `mvn clean verify`:

```sh
BUILD_SOURCES=true SOURCE_MODULES=jackson,httpclient4 python3 tools/package-artifacts.py
```

Internal dependencies are recursively included once; conflicting file paths fail the build. Test-only dependencies and third-party sources are excluded.

## Run locally

Use a full JDK 11+ including keytool and Maven 3.9. The tests create temporary certificates and listen on loopback. The second command runs just the login example and prints `Chris`.

```sh
mvn verify
mvn -pl apibridge-jdk11 -am -Dtest=QuickstartTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Run `mvn install` from the repository root to use the snapshot locally. Add one transport and, for JSON, the Jackson module. Both pull in core. No public repository release is assumed.

```xml
<dependency>
  <groupId>io.github.doc-weave-kit</groupId>
  <artifactId>apibridge-httpclient5</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
  <groupId>io.github.doc-weave-kit</groupId>
  <artifactId>apibridge-jackson</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

| Artifact | Minimum Java | Entry point |
| --- | --- | --- |
| apibridge-core | 8 | `ApiBridge.builder()`, no third-party runtime dependencies |
| apibridge-archive-commons | 8 | Optional TAR, 7Z, BZIP2 and XZ provider |
| apibridge-httpclient4 | 8 | `Apache4.factory()` |
| apibridge-httpclient5 | 8 | `Apache5.factory()` |
| apibridge-jdk11 | 11 | `JdkTransport.factory()` or `factory(executor)` |
| apibridge-jackson | 8 | `new JacksonCodec()` or `new JacksonCodec(mapper)` |

## From login headers to business data

Assume POST /login returns `{"data":{"token":"abc","ttl":3600}}`. The following client reads credentials on demand and sends `Authorization: Bearer abc` to the users endpoint. Replace the example origin and environment variables with your service configuration.

```java
import io.github.docweavekit.apibridge.*;
import static io.github.docweavekit.apibridge.Login.login;
import static io.github.docweavekit.apibridge.Credentials.credentials;
import java.time.Duration;
import java.util.Map;

// Inside your application
try (ApiClient client = ApiBridge.builder()
        .baseUrl("https://service.example")
        .transport(Apache5.factory())
        .jsonCodec(new JacksonCodec())
        .auth(login("/login")
            .credentialsHeaders("username", "password", () ->
                credentials(System.getenv("API_USER"), System.getenv("API_PASSWORD")))
            .tokenPath("data.token")
            .tokenHeader("Authorization", "Bearer %s")
            .expiresInPath("data.ttl")
            .build())
        .refreshAhead(Duration.ofSeconds(30))
        .build()) {
    Map<String, Object> user = client.get("/users/{id}")
        .path("id", 1001)
        .extract("data")
        .asMap();
}
```

In a server application, create the client at startup and close it on shutdown. Keep credential pairs in one snapshot when using a rotating secret store. A normal login uses POST with no body. Customize it with `method`, `header`, `headers`, `basic`, `json`, `form` or `configure`. Login bypasses business defaults and recovery. For fixed credentials, use `AuthenticationProvider.fixed`, `bearer` or `basic`.

- A bare `tokenHeader("X-Token")` forwards the raw value. Repeat the call to map other names. A format accepts exactly one `%s`. Headers require printable ASCII.
- Paths such as `data.accounts[0].token` support letters, digits, underscores, hyphens and zero-based array indices. Use `tokenExtractor` for other shapes. Paths never evaluate expressions.
- Omit expiry for tokens with unknown lifetime. Alternatively use `ttl(Duration)`, `expiresInPath(path, ChronoUnit.MILLIS)` or `expiresAtPath(path, Instant::parse)`. For local timestamps pass a parser that applies the service's time zone. The last expiry setting wins.
- For refresh tokens use `refresh("data.refresh", t -> new LoginRequest("/renew").header("Refresh", t), true)` on the login builder. A rejected refresh can fall back to login. Transport timeouts and TLS errors propagate. Use `success` for business login codes and `rejected` to override the default 401 rule. A 403 does not trigger recovery by default.
- `authenticate()` warms the session. `refresh()` forces renewal. `invalidateToken()` evicts local state. `unauthenticated()` skips the provider while keeping manually added headers. Keep login secrets out of global headers.

One caller performs login or refresh. Others wait within their own deadline. A cancelled waiter leaves the leader running. A cancelled leader fails the shared attempt. Other failures have a configurable one-second cooldown. Invalidating or closing prevents an old leader publishing locally and wakes waiters. A late 401 cannot evict a newer token. Optional `provider.withStore(store)` delegates external coordination to the application. Scope by account and origin, compare versions atomically and handle external eviction separately.

## Private HTTPS endpoints

```java
// Add before build() on the client builder
.tls(Tls.tls().trustCertificate(java.nio.file.Paths.get("certs/company-ca.pem")))
```

Platform trust plus supplied anchors is the default. Add `customOnly()` for isolation. Use `trustCertificates(paths...)`, `trustStore(keyStore)` or `trustStore(path, "PKCS12", passwordSupplier)` for bundles, JKS or PKCS12. Path inputs are closed internally. Close caller-provided certificate streams yourself. For pin rotation, pass both Base64 SHA-256 SPKI digests to `pinSpki`. Pinning adds to normal validation.

Built-in policies check leaf dates and require the correct SAN type. The transport verifies the hostname. A supplied `sslContext` replaces the built-in trust policy and cannot be mixed with anchors or pins. Use a verified CA or peer certificate. No trust-all switch, JVM-wide mutation or automatic redirects. Absolute links must be same-origin. Reserve `allowPlainHttp()` for local tests with synthetic credentials.

## Requests, streaming and recovery

```java
List<User> users = client.get("/users")
    .queryValues("team", Arrays.asList("a", "b"))
    .extract("data.records").asList(User.class);

try (Stream<User> rows = client.get("/users")
        .paginate(PaginationStrategy.pageNumber("page", 1))
        .size("size", 500).records("data.records").total("data.total")
        .limits(1000, 500000).stream(User.class)) {
    rows.forEach(this::process);
}

client.get("/export").timeout(Duration.ofMinutes(10))
    .onProgress((bytes, total) -> report(bytes, total))
    .downloadTo(Paths.get("report.zip"));
```

Here `User`, `process` and `report` belong to the application. Use `offset`, `cursor` or `nextUrl` for other page contracts. `items` and `batches` also fetch lazily. Empty pages stop iteration. Revisited URLs, identical consecutive record lists and an exceeded page limit raise a paging error. The row limit truncates results. Use a stable ordering with unique identifiers. Each page gets a new time budget.

| Operation | Behavior |
| --- | --- |
| GET, HEAD, POST, PUT, PATCH, DELETE | Use `path`, `query`, `queryValues`, `header`, `accept` and `contentType`. Null query values are skipped. |
| Upload | `json`, `form`, `text`, `bytes`, `file`, `stream` or `multipart(Multipart.multipart().field(...).file(...))`. Keep files stable across attempts. |
| JSON | `as(Class)`, `as(new TypeRef<List<Map<String, User>>>() {})`, `asMap` and `asList`. Missing paths, malformed JSON and empty bodies have distinct errors. JSON null and HTTP 204 map to Java null. |
| Raw response | `asBytes`, UTF-8 `asString`, `asVoid` or try-with-resources around `open()` for status, headers and body of a successful response. |
| Large data | `forEachJson` reads a top-level array one item at a time. Close `inputStream()` yourself. `downloadTo(OutputStream)` leaves the output open. Path downloads stage a sibling file, then replace the destination atomically where supported. Progress reports −1 for unknown length. |

Buffered reads default to 8 MiB. Use `maxResponseBytes` to adjust. A JSON success predicate or a rejection predicate reading the body forces buffering. Use `success(null)` to clear a global business predicate for downloads. Use `extract(null)` for the full JSON tree. Jackson copies the supplied mapper and disables default typing.

Authentication recovery has one replay. Transient retries are off by default. Opt in with `retry(RetryPolicy.bounded(3, Duration.ofMillis(100), Duration.ofSeconds(2)))`. This allows three transient attempts, jitter and Retry-After for 429, 502, 503, 504 and selected I/O failures. GET, HEAD, OPTIONS, PUT and DELETE require repeatable bodies. Only opt into POST or PATCH replay via `allowReplay()` when the service handles duplicates, for example with a stable idempotency key. One-shot streams are never replayed by the library. An ambiguous network failure can still mean a write succeeded.

Use `cancellation(() -> checkCancelled())` to throw on cancellation. Use `before` and `after` for structured per-attempt metadata. An after event measures through response release, excluding subsequent mapping work where the body was already released. URLs, headers, bodies and raw exception messages are omitted. Avoid wire logging. See [timeouts and ownership](docs/lifecycle.md) for blocking I/O limits and [contributor guidance](AGENTS.md) for build and publication steps.

## Downloads and archives

`request.download().to(path).execute()` defers the same download until execution and returns the byte count.
ZIP/GZIP codecs are built in. ArchiveCodec providers are loaded only for additional formats.

### Local archives

```java
import io.github.docweavekit.apibridge.archive.*;
import java.nio.file.Paths;
// In a method that throws IOException
ExtractResult result = Archives.open(Paths.get("report.zip"))
    .extractTo(Paths.get("output")).recursive().flatten().deleteSource()
    .limits(ExtractLimits.builder().maxOutputBytes(20L << 30).build()).execute();
```

Default: one layer, preserve paths and source, fail on conflict. With deletion of expanded
sources, a 15 GiB ZIP holding four GZ files (16 GiB) and a 1 GiB CSV produces 17 GiB in
one pass. Recursing to 19.5 GiB of CSV plus 1 GiB fails at 20.5 GiB. Exactly 19 + 1 GiB
succeeds. Staging and cumulative decoded bytes have independent limits. Serialize writes to
overlapping trees. Only delete sources you own.

Add `io.github.doc-weave-kit:apibridge-archive-commons:0.1.0-SNAPSHOT` for TAR, 7Z, XZ and BZIP2.
Compressed TAR counts as two layers. For example, one pass over a TGZ produces a TAR, and
recursive mode reads the TAR using the optional module. No archive extension is needed for ZIP/GZIP.

### Download and extract

```java
ExtractResult result = client.get("/export").download().to(Paths.get("report.zip"))
    .extractTo(Paths.get("output")).recursive().flatten().deleteSource().execute();
```

All options are applied before the first request. A completed download survives extraction failure.
Retry locally with `Archives.open(resultPath)`. A request deadline ends with the download.

Default limits include 50 GiB each for decoded and working bytes, depth 10, 10,000 entries
and a separate 30-minute extraction deadline. Check the result for incomplete expansion
and cleanup warnings. Reserve an exclusive output tree. Use OS isolation for hostile inputs.

[Extraction options, recovery and RowBind import](docs/archives.md) · [Benchmark](docs/benchmarks.md)

## License

This project is licensed under the [Apache License 2.0](LICENSE). Third-party components retain their respective licenses. Earlier MIT-licensed versions retain their original terms; see the [previous license](docs/previous-license-mit.txt).
