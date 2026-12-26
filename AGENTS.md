# ApiBridge contributor and AI guide

Before changing code, read [progress.md](progress.md) and [todo.md](todo.md). Run `git status` and preserve unrelated work. For each completed task, verify it, remove its checkbox and add a progress checkpoint in the same commit. Keep conditional extensions pending until their evidence exists.

## Design constraints

- Keep core free of third-party dependencies and Java 8 compatible. Isolate each HTTP library and Jackson in its adapter. Keep Java 11 APIs in apibridge-jdk11.
- Keep client configuration immutable after build. Requests, page builders and multipart builders are caller-local. Treat suppliers, clocks, codecs and transports as potentially shared. Avoid locks around user code and I/O.
- Preserve same-origin enforcement, hostname verification, per-client TLS and explicit ownership. Never log credentials, token material, raw payloads or full URLs. Do not commit keys or production endpoints.
- Keep transient retries separate from auth recovery. Close responses before replay. Keep cancellation and deadline checks in waits, retries and transfers. Test invalidation during login with latches.
- Update both READMEs for public API changes. Include a focused regression test. Run `mvn verify` from the root with a full JDK 11+ and keytool. Verify Java 8 separately with `mvn -pl apibridge-core test` on a JDK 8 toolchain. Run [the benchmark](docs/benchmarks.md) before making performance claims.

## Maven publication

1. For local use run `mvn install`. Keep parent and child versions aligned. A snapshot is suitable for development.
2. For an internal repository, configure an authorized server ID and credentials outside Git in the build account's Maven settings. The following example targets Maven Deploy Plugin 3.x. Set the URL to the approved snapshot repository first.
3. Run `mvn verify` on the exact revision. With publication approval, deploy from the reactor root so the parent POM and all modules are included.

```sh
mvn deploy "-DaltDeploymentRepository=internal::${MAVEN_REPOSITORY_URL}"
```

A public release requires a verified namespace, a release version, publication metadata, sources, Javadoc, signing and a configured publisher. This repository does not include release credentials or an automatic Central deployment. Never publish from routine verification.

## 中文维护说明

先查看进度、剩余任务和工作区。每完成一项，在同一提交内加入实现、测试与进度记录，并删除对应待办。核心模块保持 Java 8 兼容和零第三方运行依赖。登录、重试、取消和资源释放的改动应补充并发或故障测试。对外 API 变更同步更新中英文文档。

本机使用执行 `mvn install`。发布到内部 Maven 仓库前，在仓库外的 Maven 设置中配置与命令一致的服务器 ID 和凭据，设置内部快照仓库地址并验证整个项目。获得发布授权后从根目录执行上面的部署命令。公开发布还需完成命名空间、版本、元数据、源码、Javadoc、签名与发布通道配置。
