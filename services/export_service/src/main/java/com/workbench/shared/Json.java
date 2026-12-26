package com.workbench.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class Json {
  public static final ObjectMapper MAPPER =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .build();

  private Json() {}

  public static Map<String, Object> map(Object... pairs) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) result.put(String.valueOf(pairs[i]), pairs[i + 1]);
    return result;
  }

  public static Map<String, Object> object(Object value) {
    return value instanceof Map<?, ?> ? (Map<String, Object>) value : new LinkedHashMap<>();
  }

  public static List<Object> array(Object value) {
    return value instanceof List<?> ? (List<Object>) value : List.of();
  }

  public static List<Map<String, Object>> objects(Object value) {
    return array(value).stream().map(Json::object).toList();
  }

  public static String text(Object value) {
    return value == null ? "" : String.valueOf(value);
  }

  public static String nullableText(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  public static int integer(Object value, int fallback) {
    try {
      return Integer.parseInt(text(value));
    } catch (Exception e) {
      return fallback;
    }
  }

  public static String encode(Object value) {
    try {
      return MAPPER.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException("JSON serialization failed");
    }
  }

  public static Object decode(String value) {
    try {
      return MAPPER.readValue(value, Object.class);
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid JSON");
    }
  }

  public static String hash(Object value) {
    return sha256(encode(value));
  }

  public static String sha256(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
