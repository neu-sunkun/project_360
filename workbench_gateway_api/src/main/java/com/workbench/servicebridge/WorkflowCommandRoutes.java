package com.workbench.servicebridge;

import java.util.regex.Pattern;

final class WorkflowCommandRoutes {
  private static final String UUID = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
  private static final String ORDER = "/api/(?:portal/tr|pif-test/reviews)/orders/" + UUID;
  private static final Pattern POST = Pattern.compile(
      ORDER + "/submit|/api/pif-test/reviews/orders/" + UUID + "/ops-decision"
          + "|/api/pif-test/approvals/(?:eam|client)/" + UUID + "/approve");
  private static final Pattern PUT = Pattern.compile(ORDER + "/fields");

  private WorkflowCommandRoutes() {}

  static boolean matches(String method, String path) {
    return ("POST".equals(method) && POST.matcher(path).matches())
        || ("PUT".equals(method) && PUT.matcher(path).matches());
  }
}
