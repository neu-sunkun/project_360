package com.workbench.shared;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.regex.*;

public final class BusinessTime {
  private BusinessTime() {}

  public static String timestamp(Object value) {
    if (value == null || Json.text(value).isEmpty()) return null;
    String text = Json.text(value).replace(" ", "T");
    if (text.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?")) text += "Z";
    OffsetDateTime date = OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.ofHours(8));
    String base = date.format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss"));
    Matcher fraction = Pattern.compile("\\.(\\d+)").matcher(text);
    return base + "." + (fraction.find() ? fraction.group(1) : "000") + "+08:00";
  }
}
