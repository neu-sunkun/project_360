package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_BOOTSTRAP_DATABASE_URL",matches=".+")
class DatabaseContractTest {
  @Test void reportsAllMissingPrerequisitesTogetherWithoutDatabaseMessagesOrRows()throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_BOOTSTRAP_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/",name="entra_contract_"+UUID.randomUUID().toString().replace("-","");
    try(var admin=DriverManager.getConnection(base+"postgres",auth[0],auth[1])) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      try(var c=DriverManager.getConnection(base+name,auth[0],auth[1])) {
        for(String resource:List.of("rbac-fixture.sql","freshness-fixture.sql")) {
          String sql=new String(getClass().getResourceAsStream("/"+resource).readAllBytes(),StandardCharsets.UTF_8).replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
          c.createStatement().execute(sql);
        }
        DatabaseContract.verifyBase(c);
        var absent=assertThrows(DatabaseContract.Incomplete.class,()->DatabaseContract.verifyInstalled(c));
        assertTrue(absent.issues.contains("function:rbac.notify_access_change()"));
        assertTrue(absent.issues.contains("function:rbac.ensure_default_reviewers(uuid,uuid)"));
        assertTrue(absent.issues.contains("column:sync_state.users_delta_link:text"));
        c.createStatement().execute("DROP FUNCTION rbac.protect_directory_identity() CASCADE; DROP FUNCTION rbac.touch_updated_at() CASCADE; ALTER TABLE rbac.users DROP COLUMN mail; DROP INDEX rbac.role_assignments_user_uq");
        var missing=assertThrows(DatabaseContract.Incomplete.class,()->DatabaseContract.verifyBase(c));
        assertTrue(missing.issues.contains("function:rbac.protect_directory_identity()"));
        assertTrue(missing.issues.contains("function:rbac.touch_updated_at()"));
        assertTrue(missing.issues.contains("column:users.mail:text"));
        assertTrue(missing.issues.contains("unique-index:role_assignments(tenant_id,user_id,role_id):user_id-not-null"));
        String diagnostic=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("VERIFY_BASE_CONTRACT",missing));
        assertTrue(diagnostic.contains("code=RBAC_CONTRACT_INCOMPLETE"));
        assertTrue(diagnostic.contains("protect_directory_identity()"));assertTrue(diagnostic.contains("touch_updated_at()"));assertTrue(diagnostic.contains("users.mail:text"));
        assertFalse(diagnostic.contains(auth[1]));
      }finally{admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");}
    }
  }
}
