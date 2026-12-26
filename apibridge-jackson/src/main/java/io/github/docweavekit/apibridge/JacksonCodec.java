package io.github.docweavekit.apibridge;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.lang.reflect.Type;
import java.util.function.Consumer;

public final class JacksonCodec implements JsonCodec {
  private final ObjectMapper mapper;

  public JacksonCodec() {
    this(new ObjectMapper());
  }

  public JacksonCodec(ObjectMapper mapper) {
    this.mapper = mapper.copy().deactivateDefaultTyping();
  }

  public byte[] encode(Object value) throws IOException {
    return mapper.writeValueAsBytes(value);
  }

  public Object parse(byte[] bytes) throws IOException {
    return mapper
        .readerFor(Object.class)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .readValue(bytes);
  }

  public <T> T convert(Object tree, Type type) {
    return mapper.convertValue(tree, mapper.constructType(type));
  }

  public <T> void array(InputStream source, Class<T> element, Consumer<T> consumer)
      throws IOException {
    try (JsonParser p = mapper.getFactory().createParser(source)) {
      if (p.nextToken() != JsonToken.START_ARRAY) throw new JsonParseException(p, "Array required");
      ObjectReader reader =
          mapper.readerFor(element).without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
      while (p.nextToken() != JsonToken.END_ARRAY) {
        if (p.currentToken() == null) throw new JsonParseException(p, "Incomplete array");
        consumer.accept(reader.readValue(p));
      }
      if (p.nextToken() != null) throw new JsonParseException(p, "Trailing content");
    }
  }
}
