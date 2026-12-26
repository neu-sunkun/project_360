package com.workbench.entra;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Database role names. Code and SQL use canonical names (database/roles.txt); each environment's roles carry its
 * prefix, DATABASE_ROLE_PREFIX: dev_, uat_ or prod_. Unset or empty keeps the canonical name (local and test databases).
 */
final class DatabaseRoles {
  private static final Pattern PREFIX = Pattern.compile("((dev|uat|prod)_)?");
  /** The canonical roles this service's migrations name. Whole identifiers only, never schema-qualified names. */
  private static final Pattern ROLES = Pattern.compile("(?<![A-Za-z0-9_.])(workbench_entra_sync|workbench_rbac_manager)(?![A-Za-z0-9_])");

  private DatabaseRoles() {}

  static String name(Map<String, String> env, String canonical) {
    return prefix(env) + canonical;
  }

  /** The migration SQL with each canonical role renamed to this environment's role. */
  static String render(String sql, Map<String, String> env) {
    String prefix = prefix(env);
    return prefix.isEmpty() ? sql : ROLES.matcher(sql).replaceAll(prefix + "$1");
  }

  private static String prefix(Map<String, String> env) {
    String prefix = env.getOrDefault("DATABASE_ROLE_PREFIX", "");
    if (!PREFIX.matcher(prefix).matches())
      throw new IllegalStateException("DATABASE_ROLE_PREFIX must be empty, dev_, uat_ or prod_");
    return prefix;
  }
}
