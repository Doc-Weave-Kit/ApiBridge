# ApiBridge — Development TODO

## P2 — Optional extensions

- [ ] Rate limiting, circuit breaker, bulkheads, async calls using caller-provided/container-managed executor (no implicit unmanaged pool), mTLS, optional pin rotation helpers, optional integrations. Only implement after P0/P1 correctness and benchmark evidence.
- [ ] Consider declarative interfaces only if real user demand; do not duplicate Feign or turn library into API gateway.
