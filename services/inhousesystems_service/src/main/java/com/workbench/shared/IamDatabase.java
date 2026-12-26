package com.workbench.shared;

import com.zaxxer.hikari.HikariConfig;
import java.net.URI;

/** Enable token signing on physical connections and pin the deployed identity. */
public final class IamDatabase {
  private IamDatabase() {}

  public static void configure(HikariConfig pool, Env env, URI uri, String key) {
    String auth = env.get("DATABASE_AUTH");
    if (auth.isBlank() || "password".equals(auth)) return;
    String prefix = env.get("DATABASE_ROLE_PREFIX");
    String region = env.get("AWS_REGION");
    if (!"iam".equals(auth) || !prefix.matches("(dev|uat|prod)_") || region.isBlank()
        || !"postgresql".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawFragment() != null
        || !(prefix + "inhousesystems_role").equals(uri.getRawUserInfo()) || pool.getPassword() != null
        || !"/inhousesystems".equals(uri.getRawPath())
        || !"sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem".equals(uri.getRawQuery()))
      throw new IllegalStateException("Invalid IAM database configuration");
    pool.setJdbcUrl(pool.getJdbcUrl().replace("jdbc:postgresql:", "jdbc:aws-wrapper:postgresql:"));
    pool.setDriverClassName("software.amazon.jdbc.Driver");
    pool.addDataSourceProperty("wrapperPlugins", "iam");
    pool.addDataSourceProperty("iamRegion", region);
    String expected = prefix + switch (key) {
      case "pdpa" -> "workbench_pdpa_writer";
      case "rws" -> "workbench_rws_writer";
      default -> throw new IllegalStateException("Unknown database pool");
    };
    String role = env.get(key.toUpperCase(java.util.Locale.ROOT) + "_DATABASE_SESSION_ROLE");
    if (!expected.equals(role)) throw new IllegalStateException("Unexpected database session role");
    String init = pool.getConnectionInitSql();
    pool.setConnectionInitSql("SET ROLE \"" + role + "\"" + (init == null ? "" : "; " + init));
  }
}
