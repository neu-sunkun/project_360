package com.workbench.reporting;

import com.workbench.shared.Json;
import java.util.*;

public final class Csv {
  private Csv() {}

  public static String cell(Object value) {
    String text = value == null ? "" : Json.text(value);
    if (value instanceof String && text.matches("(?s)^\\s*[=+\\-@].*")) text = "\t" + text;
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }

  public static String line(List<?> values) {
    return String.join(",", values.stream().map(Csv::cell).toList()) + "\r\n";
  }
}
