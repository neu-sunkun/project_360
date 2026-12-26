package com.workbench.gateway;

import com.workbench.security.User;
import com.workbench.shared.ApiException;
import java.util.Arrays;
import java.util.regex.Pattern;

public final class NotificationRoute {
  static final String SERVICE = "workflow-platform-notifications";
  static final String PREFIX = "/api/services/" + SERVICE;
  static final String FORBIDDEN_CODE = "NOTIFICATION_ROUTE_FORBIDDEN";
  private static final String API = "/api/v1/";
  private static final String SEGMENT = "[A-Za-z0-9._~-]+";
  private static final Pattern RAW_PATH = Pattern.compile("/[A-Za-z0-9._~/\\-]*");
  private static final Pattern TEMPLATE_VERSIONS = Pattern.compile(API + "templates/" + SEGMENT + "/versions(?:/[0-9]+)?");
  private static final Pattern TEMPLATE_DRAFT = Pattern.compile(API + "templates/" + SEGMENT + "/draft");
  private static final Pattern RECIPIENT_GROUP = Pattern.compile(API + "recipient-groups/" + SEGMENT);
  private static final Pattern DELIVERY_RETRY = Pattern.compile(API + "deliveries/[0-9]+/retry");

  private NotificationRoute() {}

  /** Returns whether the authorized request needs the delivery-list credential. */
  static boolean requireAccess(User user, String method, String path) {
    // Match the raw path that will be forwarded, with no decoding or normalization.
    if (!RAW_PATH.matcher(path).matches() || path.contains("//")
        || Arrays.stream(path.split("/")).anyMatch(part -> part.equals(".") || part.equals(".."))
        || "bypass".equals(user.provider())) throw forbidden();

    // The existing recovery guard checks the verified superadmin and attaches the key.
    if (method.equals("POST") && DELIVERY_RETRY.matcher(path).matches()) return false;
    if (user.oid() == null || user.oid().isBlank()) throw forbidden();

    boolean emailAuthor = user.has("email-template-editor", "email-template-publisher", "superadmin");
    if (method.equals("GET")) {
      if (path.equals(API + "deliveries") && user.has("superadmin")) return true;
      if ((path.equals(API + "templates") || path.equals(API + "templates/published-page")
          || TEMPLATE_VERSIONS.matcher(path).matches())
          && (emailAuthor || user.has("workflow-editor", "workflow-publisher"))) return false;
      if ((path.equals(API + "recipient-groups") || RECIPIENT_GROUP.matcher(path).matches())
          && emailAuthor) return false;
    }
    if (method.equals("PUT") && RECIPIENT_GROUP.matcher(path).matches()
        && user.has("email-template-editor", "superadmin")) return false;
    if (emailAuthor && (TEMPLATE_DRAFT.matcher(path).matches()
        || path.equals(API + "template-authoring") || path.startsWith(API + "template-authoring/"))) return false;
    throw forbidden();
  }

  public static boolean matchesRoutePath(String path) {
    return path.equals(PREFIX) || path.startsWith(PREFIX + "/");
  }

  public static ApiException forbidden() {
    return new ApiException(403, FORBIDDEN_CODE, "Notification route access denied");
  }
}
