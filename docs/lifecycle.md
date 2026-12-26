# Transport lifecycle and failure handling

Reuse a client per origin and account. The factory passed to `transport` creates an owned transport. The application closes a `borrowedTransport` and configures its TLS, pooling, redirect, cookie and retry policy itself. Combining a borrowed transport with client TLS configuration fails at build time.

| Adapter | Connect | Read | Pool acquisition | Shutdown |
| --- | --- | --- | --- | --- |
| Apache 4 | per attempt | socket inactivity | per attempt | closes the owned pool |
| Apache 5 | pool configuration | response timeout | per attempt | closes the owned pool |
| JDK 11+ | client configuration | request timeout through response headers | no separate setting | releases references on 11–20, initiates orderly shutdown on 21+ |

The default connect, read, pool and total limits are 10, 30, 10 and 60 seconds. Each logical operation shares one monotonic budget across authentication, waiting, retries, backoff and transfer checks. A page is a separate operation. This is cooperative cancellation. Blocking DNS, socket reads, uploads, callbacks and caller output can exceed the deadline until control returns. A JDK streaming body has no independent socket read timeout. For bounded read inactivity, prefer an Apache adapter. Neither interruption nor close guarantees immediate termination of an already blocked network call.

On shutdown in Liberty, Tomcat or a standalone service, stop accepting work, signal cancellation, close outstanding response bodies, drain calls, then close the client. ApiBridge starts no scheduler. Transport libraries may use internal workers. Pass a container-managed executor to `JdkTransport.factory(executor)` where appropriate. Do not occupy all its workers with synchronous callers. The application retains executor ownership.

Inspect `ApiException.kind`, `status` and `requestId`. The body excerpt is a fixed redaction marker. Do not log nested third-party exceptions or request contents blindly. TLS failures bypass retry and authentication recovery. File I/O and direct stream reads can throw IOException. Always close `open()` and `inputStream()` results. A caller-supplied upload stream is closed once handed to the transport. Keep it in a try-with-resources block for errors before the first send.
