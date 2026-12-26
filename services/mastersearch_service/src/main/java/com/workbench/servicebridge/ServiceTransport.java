package com.workbench.servicebridge;

import java.net.URI;
import java.util.*;
import java.util.function.Function;

/**
 * Transport rules for service-auth calls, ported from Case API's ServiceTransport. HTTPS always; plain HTTP only
 * under "mesh" or the explicit dev-namespace "insecure-http-test" exception with exact allowed origins.
 */
final class ServiceTransport {
  static final String HTTP_TEST = "insecure-http-test";
  private final String mode;
  private final Set<String> origins;

  ServiceTransport(String mode, Function<String, String> settings) {
    if (!List.of("tls", "mesh", HTTP_TEST).contains(mode))
      throw new IllegalStateException("Invalid service transport");
    this.mode = mode;
    if (!HTTP_TEST.equals(mode)) {
      origins = Set.of();
      return;
    }
    if (!"dev".equals(settings.apply("SERVICE_AUTH_HTTP_TEST_NAMESPACE")))
      throw new IllegalStateException("HTTP testing requires namespace dev");
    try {
      var allowed = new HashSet<String>();
      for (String entry : settings.apply("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS").split(",", -1)) {
        URI origin = URI.create(entry.trim());
        if (!valid(origin) || !"http".equals(origin.getScheme()) || origin.getPort() < 1
            || origin.getQuery() != null || !origin.getPath().isEmpty())
          throw new IllegalArgumentException();
        allowed.add(origin(origin));
      }
      if (allowed.isEmpty() || allowed.size() > 10) throw new IllegalArgumentException();
      origins = Set.copyOf(allowed);
    } catch (Exception invalid) {
      throw new IllegalStateException("HTTP testing requires exact HTTP origins");
    }
    System.getLogger(ServiceTransport.class.getName()).log(System.Logger.Level.WARNING,
        "INSECURE HTTP TEST MODE: service JWKS is not protected in transit; remains active until explicitly disabled");
  }

  boolean allows(URI uri) {
    if (!valid(uri)) return false;
    if ("https".equals(uri.getScheme())) return true;
    return "http".equals(uri.getScheme())
        && ("mesh".equals(mode) || HTTP_TEST.equals(mode) && origins.contains(origin(uri)));
  }

  private static boolean valid(URI uri) {
    return uri.getHost() != null && !uri.getHost().contains("*") && uri.getUserInfo() == null
        && uri.getFragment() == null && uri.getPort() <= 65535;
  }

  private static String origin(URI uri) {
    return uri.getScheme() + "://" + uri.getHost().toLowerCase(Locale.ROOT)
        + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
  }
}
