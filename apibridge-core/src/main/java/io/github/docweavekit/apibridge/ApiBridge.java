package io.github.docweavekit.apibridge;

import java.time.*;
import java.util.*;
import java.util.function.*;

public final class ApiBridge {
  private ApiBridge() {}

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    String base, extract;
    RequestInterceptor before = e -> {};
    ResponseInterceptor after = e -> {};

    public Builder before(RequestInterceptor interceptor) {
      before = Objects.requireNonNull(interceptor);
      return this;
    }

    public Builder after(ResponseInterceptor interceptor) {
      after = Objects.requireNonNull(interceptor);
      return this;
    }

    RetryPolicy retry = RetryPolicy.NONE;

    public Builder retry(RetryPolicy policy) {
      retry = Objects.requireNonNull(policy);
      return this;
    }

    boolean http;
    final Headers headers = new Headers();
    final TransportConfig transport = new TransportConfig();
    AuthenticationProvider auth;
    JsonCodec codec;
    Clock clock = Clock.systemUTC();
    Duration ahead = Duration.ZERO, cooldown = Duration.ofSeconds(1);
    int connect = 10000, read = 30000, pool = 10000, total = 60000, limit = 8388608;
    Predicate<Object> success;

    public Builder baseUrl(String url) {
      base = url;
      return this;
    }

    public Builder allowPlainHttp() {
      http = true;
      return this;
    }

    public Builder header(String name, String value) {
      headers.put(name, value);
      return this;
    }

    public Builder transport(HttpTransport.Factory factory) {
      transport.factory = factory;
      return this;
    }

    public Builder borrowedTransport(HttpTransport borrowed) {
      transport.borrowed = borrowed;
      return this;
    }

    public Builder tls(Tls tls) {
      transport.tls = Objects.requireNonNull(tls);
      return this;
    }

    public Builder auth(AuthenticationProvider provider) {
      auth = provider;
      return this;
    }

    public Builder jsonCodec(JsonCodec json) {
      codec = json;
      return this;
    }

    public Builder clock(Clock clock) {
      this.clock = Objects.requireNonNull(clock);
      return this;
    }

    public Builder refreshAhead(Duration duration) {
      ahead = positiveOrZero(duration);
      return this;
    }

    public Builder failureCooldown(Duration duration) {
      cooldown = positiveOrZero(duration);
      return this;
    }

    public Builder connectTimeout(Duration timeout) {
      connect = millis(timeout);
      return this;
    }

    public Builder readTimeout(Duration timeout) {
      read = millis(timeout);
      return this;
    }

    public Builder poolTimeout(Duration timeout) {
      pool = millis(timeout);
      return this;
    }

    public Builder timeout(Duration timeout) {
      total = millis(timeout);
      return this;
    }

    public Builder maxResponseBytes(int bytes) {
      if (bytes < 1) throw new IllegalArgumentException("Invalid buffer limit");
      limit = bytes;
      return this;
    }

    public Builder success(Predicate<Object> predicate) {
      success = predicate;
      return this;
    }

    public Builder extract(String path) {
      extract = path;
      return this;
    }

    public ApiClient build() {
      return new ApiClient(this);
    }
  }

  static Duration positiveOrZero(Duration d) {
    if (d.isNegative()) throw new IllegalArgumentException("Negative duration");
    return d;
  }

  static int millis(Duration d) {
    int ms = Math.toIntExact(d.toMillis());
    if (ms < 1) throw new IllegalArgumentException("Timeout must be positive");
    return ms;
  }
}
