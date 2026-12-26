package com.workbench.servicebridge;

import com.workbench.shared.ApiException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

final class GraphValidationQuery {
  private GraphValidationQuery() {}

  /** Parse the raw query without consuming a form body. Only forward validationToken. */
  static String token(String query) {
    if (query == null || query.isEmpty()) return null;
    String token = null;
    for (String pair : query.split("&")) {
      int equals = pair.indexOf('=');
      String name = equals < 0 ? pair : pair.substring(0, equals);
      if (!name.equals("validationToken")) continue;
      if (token != null) throw ApiException.bad("Invalid validation token");
      try {
        token = URLDecoder.decode(equals < 0 ? "" : pair.substring(equals + 1), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException malformed) {
        throw ApiException.bad("Invalid validation token");
      }
    }
    return token;
  }
}
