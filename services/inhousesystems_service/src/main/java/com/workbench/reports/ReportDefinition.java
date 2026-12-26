package com.workbench.reports;

import com.workbench.security.User;
import java.util.*;
import java.util.function.*;

/** A feature adds a Spring bean implementing this contract; it is not a frontend module. */
public interface ReportDefinition {
  String key();

  default int version() {
    return 1;
  }

  Map<String, Object> validate(Map<String, Object> parameters, User principal);

  List<Map<String, Object>> columns(Map<String, Object> specification);

  default Long estimate(Map<String, Object> specification) {
    return null;
  }

  void rows(
      Map<String, Object> specification,
      Map<String, Object> principal,
      Consumer<Map<String, Object>> sink,
      BooleanSupplier cancelled);
}
