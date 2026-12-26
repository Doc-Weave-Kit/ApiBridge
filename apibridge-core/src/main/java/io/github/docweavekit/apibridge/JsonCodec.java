package io.github.docweavekit.apibridge;

import java.io.*;
import java.lang.reflect.Type;
import java.util.function.Consumer;

/** Trees use Map, List and JSON scalar values. */
public interface JsonCodec {
  byte[] encode(Object value) throws IOException;

  Object parse(byte[] bytes) throws IOException;

  <T> T convert(Object tree, Type type) throws IOException;

  <T> void array(InputStream source, Class<T> element, Consumer<T> consumer) throws IOException;
}
