package io.github.docweavekit.apibridge;

import java.util.*;

public final class LoginRequest {
  final String path;
  String method = "POST";
  final Headers headers = new Headers();
  Object json;
  Map<String, ?> form;

  public LoginRequest(String path) {
    this.path = Objects.requireNonNull(path);
  }

  public LoginRequest method(String method) {
    this.method = method;
    return this;
  }

  public LoginRequest header(String key, String value) {
    headers.put(key, value);
    return this;
  }

  public LoginRequest json(Object value) {
    json = Objects.requireNonNull(value);
    form = null;
    return this;
  }

  public LoginRequest form(Map<String, ?> value) {
    form = Objects.requireNonNull(value);
    json = null;
    return this;
  }
}
