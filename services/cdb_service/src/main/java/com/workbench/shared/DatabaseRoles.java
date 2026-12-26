package com.workbench.shared;

import java.util.regex.Pattern;

/**
 * Database role names. Code uses canonical names (database/roles.txt); each environment's roles carry its prefix,
 * DATABASE_ROLE_PREFIX: dev_, uat_ or prod_. Unset or empty keeps the canonical name (local and test databases).
 */
public final class DatabaseRoles {
  private static final Pattern PREFIX = Pattern.compile("((dev|uat|prod)_)?");

  private DatabaseRoles() {}

  public static String name(Env env, String canonical) {
    String prefix = env.get("DATABASE_ROLE_PREFIX");
    if (!PREFIX.matcher(prefix).matches())
      throw new IllegalStateException("DATABASE_ROLE_PREFIX must be empty, dev_, uat_ or prod_");
    return prefix + canonical;
  }

  /** Password fixtures use separate logins. IAM selects the restricted role on connection. */
  public static String login(Env env, java.net.URI uri, String canonical, boolean fixture) {
    String user = uri.getUserInfo().split(":", 2)[0];
    if ("iam".equals(env.get("DATABASE_AUTH"))) return name(env, "cdb_role");
    if (!fixture && !name(env, canonical).equals(user))
      throw new IllegalArgumentException("Unexpected CDB login");
    if (uri.getQuery() != null && Pattern.compile("(?i)(^|&)(user|password|options)=").matcher(uri.getQuery()).find())
      throw new IllegalArgumentException("Unexpected CDB connection override");
    return user;
  }

  /** The existing Docker-local database keeps its original NOINHERIT writer login. */
  public static boolean useLocalGroupRoles(Env env, java.net.URI uri) {
    if ("iam".equals(env.get("DATABASE_AUTH")) || !"true".equals(env.get("CDB_USE_LOCAL_GROUP_ROLES")))
      return false;
    if (!"search-db".equals(uri.getHost()) || !env.get("DATABASE_ROLE_PREFIX").isEmpty())
      throw new IllegalArgumentException("Legacy CDB group roles require the local Docker database");
    return true;
  }
}
