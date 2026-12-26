package io.github.docweavekit.apibridge;

import java.time.Instant;
import java.util.function.Supplier;

/**
 * Optional application cache for one account and origin. Invoked on a local login leader only.
 * Implementations must atomically reject a matching stale version, check expiry, and coordinate
 * concurrent clients. Invoke load synchronously at most once, and never retain its closure.
 * ApiClient invalidation and close affect only the local session. The owner controls external
 * eviction.
 */
@FunctionalInterface
public interface TokenStore {
  Token acquire(Instant now, Token rejectedOrExpiring, Supplier<Token> load);
}
