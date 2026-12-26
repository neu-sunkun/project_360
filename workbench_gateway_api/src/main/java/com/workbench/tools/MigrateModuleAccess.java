package com.workbench.tools;

import com.workbench.shared.Resources;
import java.nio.file.*;
import java.sql.*;
import java.util.Map;

/** Explicit owner-only release command. The serving pool switches to the restricted manager role. */
public final class MigrateModuleAccess {
  private MigrateModuleAccess(){}
  public static void run(Map<String,String> env)throws Exception {
    run(env, false);
  }
  public static void runRequestTypeAccess(Map<String,String> env)throws Exception {
    run(env, true);
  }
  private static void run(Map<String,String> env, boolean requestTypes)throws Exception {
    if ("iam".equals(env.get("DATABASE_AUTH"))) {
      String prefix = env.get("DATABASE_ROLE_PREFIX");
      String url = env.get("MODULE_ACCESS_JDBC_URL");
      String region = env.get("AWS_REGION");
      if (prefix == null || !prefix.matches("(dev|uat|prod)_") || region == null || region.isBlank()
          || url == null || !url.matches("jdbc:aws-wrapper:postgresql://[A-Za-z0-9.-]+:[0-9]+/entra_access[?]"
              + "sslmode=verify-full&sslrootcert=/app/rds-global-bundle[.]pem"))
        throw new IllegalArgumentException("Invalid IAM migration configuration");
      var properties = new java.util.Properties();
      properties.setProperty("wrapperPlugins", "iam");
      properties.setProperty("iamRegion", region);
      properties.setProperty("user", prefix + "entra_access_role");
      try (var connection = DriverManager.getConnection(url, properties)) {
        migrate(connection, prefix, requestTypes ? new String[]{"sql/rbac-request-type-access.sql"}
            : new String[]{"sql/rbac-module-access.sql", "sql/rbac-workflow-task-role.sql", "sql/rbac-request-type-access.sql"});
      }
      return;
    }
    Path owner=Path.of(env.getOrDefault("MODULE_ACCESS_OWNER_DIRECTORY","/run/secrets/rds-admin"));
    String username=Files.readString(owner.resolve(Files.exists(owner.resolve("username"))?"username":"user")).trim();
    String password=Files.readString(owner.resolve("password")).trim();
    String jdbc=env.get("MODULE_ACCESS_JDBC_URL");
    if(username.isBlank()||password.isBlank()||jdbc==null||!jdbc.startsWith("jdbc:postgresql://"))throw new IllegalArgumentException("Owner configuration required");
    try(var c=DriverManager.getConnection(jdbc,username,password)){
      if(requestTypes) migrateRequestTypeAccess(c); else migrate(c);
    }
    System.out.println((requestTypes ? "Request type" : "Module") + " access policy migration ready; existing roles, directory data and seven tables retained.");
  }
  public static void migrate(Connection c)throws SQLException {
    migrate(c, "", "sql/rbac-module-access.sql", "sql/rbac-workflow-task-role.sql", "sql/rbac-request-type-access.sql");
  }
  public static void migrateRequestTypeAccess(Connection c)throws SQLException {
    migrate(c, "", "sql/rbac-request-type-access.sql");
  }
  private static void migrate(Connection c, String prefix, String... resources)throws SQLException {
    var sql=c.createStatement();
    sql.execute("SET statement_timeout='120s'; SET lock_timeout='10s'; SET TIME ZONE 'Asia/Singapore'");
    sql.execute("SELECT pg_advisory_lock(hashtextextended('rbac:module-access-migration',0))");
    Exception primary=null;
    try {
      try(var r=sql.executeQuery("SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'")){r.next();if(r.getInt(1)!=7)throw new SQLException("Existing RBAC schema required","55000");}
      try(var r=sql.executeQuery("SELECT count(*) FROM pg_trigger WHERE tgrelid=to_regclass('rbac.sync_state') AND tgenabled IN ('O','A') AND ((tgname='audit_change' AND tgfoid=to_regprocedure('rbac.audit_change()')) OR (tgname='notify_access_cache' AND tgfoid=to_regprocedure('rbac.notify_access_change()')))")){r.next();if(r.getInt(1)!=2)throw new SQLException("Existing RBAC audit/cache triggers required","55000");}
      for (String resource : resources) sql.execute(Resources.text(resource).replace("workbench_rbac_manager", prefix + "workbench_rbac_manager"));
    }catch(SQLException|RuntimeException failure){primary=failure;throw failure;}finally{
      // Explicit migration BEGIN may have failed; rollback before releasing the session lock.
      try{sql.execute("ROLLBACK");sql.execute("SELECT pg_advisory_unlock(hashtextextended('rbac:module-access-migration',0))");}
      catch(SQLException cleanup){if(primary!=null)primary.addSuppressed(cleanup);else throw cleanup;}
    }
  }
}
