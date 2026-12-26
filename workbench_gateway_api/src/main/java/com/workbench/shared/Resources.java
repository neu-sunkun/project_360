package com.workbench.shared;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;

public final class Resources {
  private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();

  private Resources() {}

  public static String text(String path) {
    return CACHE.computeIfAbsent(
        path,
        key -> {
          try (var stream = new ClassPathResource(key).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
          } catch (Exception e) {
            throw new IllegalStateException("Missing resource: " + key);
          }
        });
  }

  public static Object json(String path) {
    return Json.decode(text(path));
  }
}
