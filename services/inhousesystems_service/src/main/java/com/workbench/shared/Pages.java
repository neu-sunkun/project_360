package com.workbench.shared;
import java.util.*;
public final class Pages {
  public static int page(Map<String, String> params, String key, int fallback, int max) {
    String text = params.get(key);
    if (text == null) return fallback;
    try {
      int value = Integer.parseInt(text);
      if (value < 0 || value > max) throw new NumberFormatException();
      return value;
    } catch (Exception e) {
      throw ApiException.bad("Invalid pagination value");
    }
  }

  public static Object paged(List<?> rows, int page, int size) {
    return Json.map(
        "items",
        rows.subList(0, Math.min(rows.size(), size)),
        "page",
        page,
        "pageSize",
        size,
        "hasPrevious",
        page > 0,
        "hasNext",
        rows.size() > size);
  }
}
