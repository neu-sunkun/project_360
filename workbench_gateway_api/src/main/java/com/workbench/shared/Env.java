package com.workbench.shared;

import java.nio.file.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Environment first. Local untracked configuration is never packaged in the application. */
@Component
public class Env {
  private final Environment environment;

  public Env(Environment environment) {
    this.environment = environment;
  }

  public String get(String name, String fallback) {
    String value = environment.getProperty(name);
    return value == null || value.isBlank() ? fallback : unquote(value.trim());
  }

  public String get(String name) {
    return get(name, "");
  }

  public boolean flag(String name) {
    return "true".equalsIgnoreCase(get(name));
  }

  public int number(String name, int fallback) {
    try {
      return Integer.parseInt(get(name));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  public List<String> list(String name, String fallback) {
    return Arrays.stream(get(name, fallback).split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .toList();
  }

  private static String unquote(String value) {
    return value.length() >= 2
            && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))
        ? value.substring(1, value.length() - 1)
        : value;
  }

  public static void loadLocalFile() {
    Path path = Path.of(System.getenv().getOrDefault("WORKBENCH_ENV_FILE", ".env.local"));
    loadFile(path, false);
    // Optional feature configuration cannot override existing authentication/database settings.
    Path graph =
        Path.of(System.getenv().getOrDefault("WORKBENCH_GRAPH_ENV_FILE", ".env.graph.local"));
    loadFile(graph, true);
  }

  private static void loadFile(Path path, boolean graphOnly) {
    if (!Files.isRegularFile(path)) return;
    try {
      for (String line : Files.readAllLines(path)) {
        String trimmed = line.trim();
        int at = trimmed.indexOf('=');
        if (trimmed.startsWith("#") || at < 1) continue;
        String key = trimmed.substring(0, at).trim();
        if (graphOnly && !key.startsWith("ENTRA_GRAPH_")) continue;
        if (System.getenv(key) == null && System.getProperty(key) == null)
          System.setProperty(key, unquote(trimmed.substring(at + 1).trim()));
      }
    } catch (Exception e) {
      throw new IllegalStateException("Local environment file could not be read");
    }
  }
}
