package io.github.docweavekit.apibridge;

@FunctionalInterface
public interface RequestInterceptor {
  void accept(ExchangeEvent event);
}
