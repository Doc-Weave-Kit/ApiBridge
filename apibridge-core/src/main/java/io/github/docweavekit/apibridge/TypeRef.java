package io.github.docweavekit.apibridge;

import java.lang.reflect.*;
import java.util.*;

public abstract class TypeRef<T> {
  final Type type =
      ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];

  static Type list(Type item) {
    return new ParameterizedType() {
      public Type getRawType() {
        return List.class;
      }

      public Type getOwnerType() {
        return null;
      }

      public Type[] getActualTypeArguments() {
        return new Type[] {item};
      }
    };
  }
}
