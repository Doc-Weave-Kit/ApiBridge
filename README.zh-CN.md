# ApiBridge 中文指南

[English](README.md) · [可运行示例](apibridge-jdk11/src/test/java/io/github/docweavekit/apibridge/QuickstartTest.java) · [开发与发布](AGENTS.md) · [进度](progress.md)

ApiBridge 适用于先向登录接口发送账号密码、从 JSON 中提取令牌，再调用业务接口的 Java 项目。每个服务和账号复用一个客户端。并发请求共享令牌和连接池，每次调用创建独立的请求对象。


## 下载自定义源码包

进入 [GitHub Actions](https://github.com/Doc-Weave-Kit/ApiBridge/actions/workflows/build.yml)，选择 **Run workflow**，勾选需要的扩展模块。Core 自动包含且只合并一次。下载 Artifacts 中的 `apibridge-custom-standalone-sources.zip`，将 Java 包目录复制至 `src/main/java`，如有 `resources/` 则复制其内容至 `src/main/resources`。第三方依赖由使用者提供。选择 JDK11 模块时需要 Java 11+，否则支持 Java 8+；不选扩展时只包含 Core。

手动运行仍提供各模块独立源码包及普通 JAR；Push/Tag 自动运行仅生成 JAR 和校验文件。本地执行 `mvn clean verify` 后可运行：

```sh
BUILD_SOURCES=true SOURCE_MODULES=jackson,httpclient4 python3 tools/package-artifacts.py
```

内部生产依赖递归去重，重复文件路径报错，不包含测试依赖及第三方源码。

## 构建与使用

使用完整的 JDK 11 或以上版本，以及 Maven 3.9。测试会调用 keytool 生成临时证书，并启动本地 HTTP 和 HTTPS 服务。第二条命令只运行登录示例，成功后输出 `Chris`。第三条命令将快照安装到本机 Maven 仓库。

```sh
mvn verify
mvn -pl apibridge-jdk11 -am -Dtest=QuickstartTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn install
```

业务项目选择一个传输模块。需要 JSON 时再添加 Jackson 模块，两者都会引入核心模块。下列版本用于本地构建，尚未发布到 Maven Central。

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

| 模块 | 最低 Java 版本 | 入口 |
| --- | --- | --- |
| apibridge-core | 8 | `ApiBridge.builder()`，无第三方运行依赖 |
| apibridge-archive-commons | 8 | 可选压缩格式扩展，自动发现 |
| apibridge-httpclient4 | 8 | `Apache4.factory()` |
| apibridge-httpclient5 | 8 | `Apache5.factory()` |
| apibridge-jdk11 | 11 | `JdkTransport.factory()`，可传入容器管理的执行器 |
| apibridge-jackson | 8 | `new JacksonCodec()` 或 `new JacksonCodec(mapper)` |

## 用请求头登录

假设登录响应是 `{"data":{"token":"abc","ttl":3600}}`。下面的代码按需读取凭据，在业务请求中发送 `Authorization: Bearer abc`。使用前替换服务地址和环境变量。若接口没有返回有效期，删除 `expiresInPath` 和 `refreshAhead` 两行。

```java
import io.github.docweavekit.apibridge.*;
import static io.github.docweavekit.apibridge.Login.login;
import static io.github.docweavekit.apibridge.Credentials.credentials;
import java.time.Duration;
import java.util.Map;

// 在应用方法中使用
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

在 Tomcat 或 Liberty 中，建议启动时创建客户端，停机时统一关闭。凭据轮换时，从密钥服务一次读取配对的账号和密码。登录默认发送无请求体的 POST，可用 `method`、`header`、`headers`、`basic`、`json`、`form` 或 `configure` 定制。登录请求独立于业务请求头和重放流程。固定令牌、API Key 和 Basic 可使用 `AuthenticationProvider.bearer`、`fixed` 和 `basic`。

- `tokenHeader("X-Token")` 直接写入令牌，可以重复调用映射多个请求头。自定义格式只允许一个 `%s`。请求头值限可打印 ASCII。
- `data.accounts[0].token` 支持字母、数字、下划线、连字符和从零开始的数组下标。更复杂的结构可用 `tokenExtractor`。
- 令牌有效期可选 `ttl(Duration)`、`expiresInPath(path, ChronoUnit.MILLIS)` 或 `expiresAtPath(path, Instant::parse)`，以最后设置的规则为准。返回本地时间时，在解析函数中明确时区。未知有效期的令牌一直缓存至被拒绝或手动失效。
- 刷新令牌可在登录配置中使用 `refresh("data.refresh", t -> new LoginRequest("/renew").header("Refresh", t), true)`。最后一个参数允许刷新被拒后回退登录。网络超时或 TLS 错误直接抛出。用 `success` 检查登录业务码，`rejected` 自定义失效判断。默认只有 401 触发恢复，403 不触发。
- `authenticate()` 提前登录，`refresh()` 主动刷新，`invalidateToken()` 清除本地状态。`unauthenticated()` 跳过认证提供器，保留手动配置的请求头。不要将登录密码放入全局请求头。

同一客户端只允许一个调用者负责刷新。其他调用者有独立的等待时限。等待者取消不影响共享登录，负责登录的线程取消会使该次共享登录失败。其他失败默认冷却一秒。关闭或手动失效会唤醒等待者，阻止旧登录结果写回。迟到的 401 无法清除更新的令牌。使用 `provider.withStore(store)` 对接外部存储时，应用需按服务和账号隔离，原子比较版本，并自行管理外部缓存失效。

## 信任内部 HTTPS 证书

在客户端构建器的 `build()` 之前添加以下配置。

```java
.tls(Tls.tls().trustCertificate(java.nio.file.Paths.get("certs/company-ca.pem")))
```

默认保留系统信任，同时加入指定的证书。只信任指定证书时加 `customOnly()`。可用 `trustCertificates(paths...)`、`trustStore(keyStore)` 或 `trustStore(path, "PKCS12", passwordSupplier)` 加载多张证书、JKS 或 PKCS12。库会关闭自己打开的文件，调用方传入的证书流需自行关闭。使用 `pinSpki` 时可同时配置新旧公钥的 Base64 SHA-256 摘要，证书链仍需通过检查。

内置信任策略检查证书有效期和 SAN 类型，适配器校验主机名。自定义 `sslContext` 接管信任策略，不能混用额外证书或指纹。请使用经核验的证书。库不提供全信任开关，不修改 JVM 全局配置，不自动跟随重定向。绝对链接必须同源。`allowPlainHttp()` 仅建议用于使用模拟凭据的本地测试。

## 分页、文件与重试

下面示例中的 `User`、`process` 和 `report` 由业务项目提供。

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

分页支持页码、`offset`、`cursor` 和 `nextUrl`。可用 `items` 逐条处理，或用 `batches` 分批处理。空页结束，重复 URL、连续两页记录完全相同或超过页数上限会报错，达到记录上限时截断。建议使用稳定排序并返回唯一标识。每页使用独立的时间预算。

| 操作 | 用法 |
| --- | --- |
| 请求参数 | GET、HEAD、POST、PUT、PATCH、DELETE 均可使用 `path`、`query`、`queryValues`、`header`、`accept` 和 `contentType`。查询参数的 null 值会跳过。 |
| 上传 | 支持 `json`、`form`、`text`、`bytes`、`file`、`stream` 和 `multipart(Multipart.multipart().field(...).file(...))`。可重试文件在调用期间应保持不变。 |
| JSON 映射 | 使用 `as(Class)`、`as(new TypeRef<List<Map<String, User>>>() {})`、`asMap` 或 `asList`。路径缺失、格式错误和空响应体分别报错。JSON null 和 HTTP 204 映射为 Java null。 |
| 原始响应 | 使用 `asBytes`、按 UTF-8 解码的 `asString` 或 `asVoid`。用 try-with-resources 管理 `open()` 返回的成功响应，可读取状态、响应头和流。 |
| 大文件 | `forEachJson` 逐项读取顶层数组。`inputStream()` 需自行关闭。`downloadTo(OutputStream)` 保持调用方的输出流开启。下载到路径时先写同目录临时文件，成功后优先原子替换。总长度未知时进度回调收到 −1。 |

默认缓冲上限为 8 MiB，可用 `maxResponseBytes` 更改。业务成功判断或读取 JSON 的失效判断会触发缓冲。下载请求可用 `success(null)` 取消全局业务判断。`extract(null)` 使用完整 JSON。Jackson 复制传入的 ObjectMapper 并关闭默认多态类型。

认证恢复最多重放一次。普通重试默认关闭。可用 `retry(RetryPolicy.bounded(3, Duration.ofMillis(100), Duration.ofSeconds(2)))` 配置最多三次尝试，支持随机退避、Retry-After、429、502、503、504 和部分网络故障。GET、HEAD、OPTIONS、PUT、DELETE 的请求体必须可重复读取。只有服务端能去重时才对 POST 或 PATCH 使用 `allowReplay()`，例如使用稳定的幂等键。一次性流不会自动重发。网络报错时，写操作仍可能已经成功。

## 超时、资源和诊断

默认连接、读取、等待连接池和总超时分别为 10、30、10 和 60 秒。登录、等待、重试、退避与传输共享总预算。通过 `cancellation(() -> checkCancelled())` 抛异常取消。取消和总超时依赖检查点，无法强制立即打断阻塞中的网络或文件操作。JDK 适配器收到响应头后没有独立的流读取超时。需要限制读取空闲时间时优先使用 Apache 适配器。

用 `before` 和 `after` 接收各次传输的请求 ID、状态、耗时、重试和字节数。事件省略 URL、请求头、正文和原始异常文本。排错时读取 `ApiException.kind`、`status`、`requestId`，避免直接打印第三方异常链和网络报文。

工厂创建的传输由客户端关闭，`borrowedTransport` 的 TLS、连接池、重试和关闭由调用方负责。关闭应用时先停止接收新请求，发出取消信号，释放已打开的响应，等待调用结束，再关闭客户端。容器管理的执行器交由容器回收。详见[生命周期说明](docs/lifecycle.md)。

## 基准测试

三轮 JDK 11 本地测试均在 64 MiB 堆下完成 50 万行模拟分页和 128 MiB 模拟流式下载。每轮 100 个调用者同时检查过期令牌，仅一次加载。原生 JDK 客户端与 ApiBridge 的耗时顺序在不同轮次发生变化，无法据此认定性能提升。参见[原始数据与复现方法](docs/benchmarks.md)。

## 下载与压缩包

`request.download().to(path).execute()` 在执行时才下载，返回字节数。
内置 ZIP/GZIP，仅在需要其他格式时查找 ArchiveCodec 扩展。

### 本地解压

```java
import io.github.docweavekit.apibridge.archive.*;
import java.nio.file.Paths;
// 在声明 throws IOException 的方法内执行
ExtractResult result = Archives.open(Paths.get("report.zip"))
    .extractTo(Paths.get("output")).recursive().flatten().deleteSource()
    .limits(ExtractLimits.builder().maxOutputBytes(20L << 30).build()).execute();
```

默认只解一层、保留目录和源文件，遇到冲突报错。假设 15 GiB ZIP 包含四个总计 16 GiB 的 GZ 和一个 1 GiB CSV。
启用删除已展开源文件时，单层输出为 17 GiB。递归后若四份 CSV 共 19.5 GiB，合计 20.5 GiB，触发回滚。
若为 19 GiB，合计恰好 20 GiB，允许通过。临时占用和累计解码量分别计费。目标目录重叠时由调用方串行执行，只删除自己拥有的源文件。

TAR、7Z、XZ 和 BZIP2 需要添加 `io.github.doc-weave-kit:apibridge-archive-commons:0.1.0-SNAPSHOT`。
压缩的 TAR 计两层，例如 TGZ 只解一层时得到 TAR，递归展开 TAR 才需要扩展。ZIP/GZIP 无需该模块。

### 下载并解压

```java
ExtractResult result = client.get("/export").download().to(Paths.get("report.zip"))
    .extractTo(Paths.get("output")).recursive().flatten().deleteSource().execute();
```

所有配置都在首次请求前生效。下载成功后若解压失败，会保留下载文件，可以通过 `Archives.open(resultPath)` 本地重试。
请求超时只覆盖下载阶段。

默认跨层累计解码量与工作区各限 50 GiB，最多 10 层、10,000 个条目，解压超时 30 分钟。
用户调高最终产物上限时也要检查另外两个字节上限。已有目录逐文件发布，失败时尽力恢复原文件。
调用方须独占写入目标目录。强不可信的输入建议在有操作系统资源限制的独立进程中处理。

- `deleteSource()` 等于 `DeletePolicy.ALL`，只在完整提交后删除根文件。默认保留展开过的嵌套压缩包并计入产物。
- `recursive(3)` 的根为第一层。达到上限时默认保留未展开的压缩包及根文件，返回 `INCOMPLETE`，也可设 `onDepthLimit(DepthLimitPolicy.FAIL)`。
- `onConflict` 支持 `FAIL`、`SKIP`、`OVERWRITE`、`RENAME`。最终计费只统计保留下来的输出。
- `onProgress` 会收到暂存进度，`onFileExtracted` 在提交后触发。失败时查看 `ArchiveException.getRecoveryPaths()`。成功后仍要检查 `getWarnings()`。

[解压配置、失败恢复和 RowBind 批量导入示例](docs/archives.md) · [性能测试](docs/benchmarks.md)
