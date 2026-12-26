package io.github.docweavekit.apibridge;

@FunctionalInterface
public interface ResponseInterceptor {
  void accept(ExchangeEvent event);
}
