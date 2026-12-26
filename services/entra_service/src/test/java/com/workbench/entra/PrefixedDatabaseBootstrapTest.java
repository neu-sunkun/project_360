package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Its own disposable Postgres instance: roles are instance-wide, and this test must see only prefixed ones. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_PREFIXED_BOOTSTRAP_DATABASE_URL",matches=".+")
class PrefixedDatabaseBootstrapTest {
  @TempDir Path temp;

  @Test void bootstrapCreatesAndGrantsOnlyTheEnvironmentsSyncLogin() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_PREFIXED_BOOTSTRAP_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    String tenant="10000000-0000-0000-0000-000000000002",password="c".repeat(64);
    Files.writeString(temp.resolve("username"),auth[0]);Files.writeString(temp.resolve("password"),auth[1]);Files.writeString(temp.resolve("sync.password"),password);
    var env=new HashMap<>(Map.of("ENTRA_BOOTSTRAP_ADMIN_DIRECTORY",temp.toString(),"ENTRA_SYNC_JDBC_URL",base+"entra_access",
      "ENTRA_SYNC_DB_PASSWORD_FILE",temp.resolve("sync.password").toString(),"ENTRA_GRAPH_TENANT_ID",tenant,"ENTRA_BOOTSTRAP_SQL_DIRECTORY","database",
      "DATABASE_ROLE_PREFIX","uat_"));
    try(var admin=DriverManager.getConnection(base+"postgres",auth[0],auth[1])) {
      assertEquals(0,count(admin,"SELECT count(*) FROM pg_roles WHERE rolname LIKE '%workbench_entra_sync'"),
        "Use a clean disposable PostgreSQL instance for the prefixed bootstrap test");
      admin.createStatement().execute("CREATE DATABASE entra_access");
      try(var c=DriverManager.getConnection(base+"entra_access",auth[0],auth[1])) {
        for(String resource:List.of("rbac-fixture.sql","freshness-fixture.sql")) {
          String sql=new String(getClass().getResourceAsStream("/"+resource).readAllBytes(),StandardCharsets.UTF_8).replace("﻿","").replaceAll("(?m)^\\\\.*$","");
          c.createStatement().execute(sql);
        }
        c.createStatement().execute("INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES('"+tenant+"',false)");

        var bad=new HashMap<>(env);bad.put("DATABASE_ROLE_PREFIX","staging_");
        var refused=assertThrows(DatabaseBootstrap.Failure.class,()->DatabaseBootstrap.run(bad));
        assertTrue(DatabaseBootstrap.diagnostic(refused).contains("step=VALIDATE_CONFIGURATION"),DatabaseBootstrap.diagnostic(refused));
        assertEquals(0,count(c,"SELECT count(*) FROM pg_roles WHERE rolname LIKE '%workbench_entra_sync'"),"A refused prefix changes nothing");

        DatabaseBootstrap.run(env);
        assertEquals(1,count(c,"SELECT count(*) FROM pg_roles WHERE rolname='uat_workbench_entra_sync' AND rolcanlogin"));
        assertEquals(0,count(c,"SELECT count(*) FROM pg_roles WHERE rolname='workbench_entra_sync'"),"No unprefixed login");
        assertEquals(1,count(c,"SELECT count(*) WHERE has_database_privilege('uat_workbench_entra_sync','entra_access','CONNECT')"));
        assertEquals(1,count(c,"SELECT count(*) WHERE has_any_column_privilege('uat_workbench_entra_sync','rbac.users','INSERT')"));
        assertEquals(1,count(c,"SELECT count(*) WHERE has_function_privilege('uat_workbench_entra_sync','rbac.ensure_default_reviewers(uuid,uuid)','EXECUTE')"));
        try(var sync=DriverManager.getConnection(base+"entra_access","uat_workbench_entra_sync",password)) {
          sync.createStatement().execute("SELECT users_delta_link FROM rbac.sync_state LIMIT 0");
        }
        DatabaseBootstrap.run(env); // repeatable: the existing prefixed login is reused, not recreated
        assertEquals(1,count(c,"SELECT count(*) FROM pg_roles WHERE rolname='uat_workbench_entra_sync'"));
      } finally {
        try(var cleanup=admin.createStatement()) {
          cleanup.execute("DROP DATABASE entra_access WITH (FORCE)");
          cleanup.execute("DROP ROLE IF EXISTS uat_workbench_entra_sync");
        }
      }
    }
  }

  private static int count(Connection c,String sql) throws SQLException {
    try(var row=c.createStatement().executeQuery(sql)){row.next();return row.getInt(1);}
  }
}
