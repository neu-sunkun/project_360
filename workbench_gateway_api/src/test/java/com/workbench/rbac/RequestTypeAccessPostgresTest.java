package com.workbench.rbac;

import static com.workbench.rbac.ModuleAccessPostgresTest.ADMIN;
import static com.workbench.rbac.ModuleAccessPostgresTest.MEMBER;
import static com.workbench.rbac.ModuleAccessPostgresTest.OTHER;
import static com.workbench.rbac.ModuleAccessPostgresTest.ROOT;
import static com.workbench.rbac.ModuleAccessPostgresTest.T;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.TokenVerifier;
import com.workbench.security.User;
import com.workbench.shared.*;
import com.workbench.tools.MigrateModuleAccess;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.PGConnection;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL", matches=".+")
class RequestTypeAccessPostgresTest {
  @Test void ownerMigrationAndAdminApiApplyAuditedTenantPolicy(@TempDir Path temp) throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String[] credentials = uri.getUserInfo().split(":", 2);
    String base = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String name = "wb_type_access_" + UUID.randomUUID().toString().replace("-", "");
    try (var admin = DriverManager.getConnection(base + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("CREATE DATABASE " + name);
      boolean createdManager = false;
      try (var owner = DriverManager.getConnection(base + name, credentials[0], credentials[1])) {
        owner.createStatement().execute(Resources.text("rbac-schema.sql").replace("\uFEFF", "").replaceAll("(?m)^\\\\.*$", ""));
        for (String migration : List.of("rbac-freshness-policy.sql", "rbac-access-cache.sql"))
          owner.createStatement().execute(Resources.text("sql/" + migration));
        try (var role = owner.createStatement().executeQuery("SELECT 1 FROM pg_roles WHERE rolname='workbench_rbac_manager'")) {
          createdManager = !role.next();
        }
        if (createdManager) owner.createStatement().execute("CREATE ROLE workbench_rbac_manager NOSUPERUSER NOCREATEDB NOCREATEROLE");
        // The EKS release Job runs only this path, so it alone must create the request type column.
        MigrateModuleAccess.migrate(owner);
        MigrateModuleAccess.migrate(owner);
        owner.createStatement().execute("GRANT USAGE ON SCHEMA rbac TO workbench_rbac_manager; GRANT SELECT ON rbac.sync_state TO workbench_rbac_manager");
        owner.createStatement().execute("SET ROLE workbench_rbac_manager");
        assertEquals("42501", assertThrows(SQLException.class, () -> owner.createStatement()
            .execute("UPDATE rbac.sync_state SET last_successful_sync_at=now() WHERE false")).getSQLState());
        owner.createStatement().execute("RESET ROLE");

        String key = "synthetic-request-type-workflow-key-123456789";
        Path keyFile = Files.writeString(temp.resolve("workflow.key"), key);
        Path modulesFile = Files.writeString(temp.resolve("modules.json"), """
            {"modules":[{"key":"cases","roles":["admin"]}]}
            """);
        var env = new Env(new MockEnvironment().withProperty("ENTRA_TENANT_ID", T)
            .withProperty("EXECUTION_RECOVERY_GATEWAY_KEY_FILE", keyFile.toString())
            .withProperty("MODULES_CONFIG_PATH", modulesFile.toString())
            .withProperty("ENTRA_ACCESS_DATABASE_URL", "postgresql://" + uri.getRawUserInfo() + "@"
                + uri.getHost() + ":" + uri.getPort() + "/" + name));
        var db = new Database(env);
        var cache = new RbacAccessCache(db, env);
        try {
          var rbac = new RbacService(db, env);
          var registry = new ModuleRegistry(env, new ModuleAccessStore(db, env, cache));
          var moduleAccess = new ModuleAccessService(rbac, registry);
          for (String tenant : List.of(T, OTHER)) {
            db.update("entra_access", "INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES($1::uuid,false)", tenant);
            for (String oid : List.of(ROOT, ADMIN, MEMBER))
              db.update("entra_access", "INSERT INTO rbac.users(tenant_id,id,entra_object_id,account_enabled) VALUES($1::uuid,$2::uuid,$2::uuid,true)", tenant, oid);
            for (var grant : Map.of("superadmin", ROOT, "admin", ADMIN, "reviewer", MEMBER, "approver", MEMBER).entrySet()) {
              db.update("entra_access", "INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES($1::uuid,$2,$2)", tenant, grant.getKey());
              db.update("entra_access", """
                INSERT INTO rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id)
                SELECT $1::uuid,id,$2::uuid,'GRANT','Fixture',$3::uuid,$3::uuid FROM rbac.roles WHERE tenant_id=$1::uuid AND code=$4
                """, tenant, grant.getValue(), ROOT, grant.getKey());
            }
          }
          var service = new RequestTypeAccessService(rbac);
          var mvc = MockMvcBuilders.standaloneSetup(new RbacController(rbac), new RequestTypeAccessController(service))
              .setControllerAdvice(new ApiErrors()).build();
          String path = "/api/rbac/request-type-access";
          var root = user(T, ROOT);
          var operator = user(T, ADMIN);
          var member = user(T, MEMBER);
          mvc.perform(get(path).requestAttr("user", operator))
              .andExpect(status().isOk()).andExpect(jsonPath("$.canManage").value(false))
              .andExpect(jsonPath("$.roles[?(@.code == 'reviewer')].display_name").value("reviewer"))
              .andExpect(jsonPath("$.roles[?(@.code == 'reviewer')].is_active").value(true));
          mvc.perform(get(path).requestAttr("user", member)).andExpect(status().isForbidden());

          var original = role(service, root, "reviewer");
          assertEquals(Map.of(), original.get("grants"));
          assertTrue(original.containsKey("updatedAt"));
          assertNull(original.get("updatedAt"));
          var approverId = db.query("entra_access", "SELECT id FROM rbac.roles WHERE tenant_id=$1::uuid AND code='approver'", T)
              .getFirst().get("id");
          rbac.create(root, "unrelated-assignment", "assignments", Json.map(
              "roleId", approverId.toString(), "targetType", "USER", "targetId", ADMIN,
              "effect", "GRANT", "auditNote", "Synthetic unrelated role assignment"));
          assertEquals(original.get("version"), role(service, root, "reviewer").get("version"));
          String longestCode = "A".repeat(40);
          var read = body(original.get("version"), Map.of("PIF_ORDER", "READ", "OTHER", "WRITE",
              "1A", "READ", "_B", "WRITE", longestCode, "READ"));
          assertStatus(403, () -> service.update(operator, "fixture", "reviewer", read));
          assertStatus(404, () -> service.update(root, "fixture", "missing", read));
          assertStatus(400, () -> service.update(root, "fixture", "reviewer", Json.map("version", original.get("version"), "grants", Map.of())));
          var overLimit = new LinkedHashMap<String,String>();
          for (int i = 0; i < 101; i++) overLimit.put("TYPE_" + i, "READ");
          for (Object invalid : List.of(List.of("PIF_ORDER"), Map.of("pif_order", "READ"),
              Map.of("A", "READ"), Map.of("A".repeat(41), "READ"), Map.of("BAD-CODE", "READ"),
              Map.of("PIF_ORDER", "read"), Map.of("PIF_ORDER", 2), overLimit))
            assertStatus(400, () -> service.update(root, "fixture", "reviewer", body(original.get("version"), invalid)));

          var tokens = mock(TokenVerifier.class);
          when(tokens.verify("fixture-token", true)).thenReturn(member);
          var workflow = new WorkflowRbacController(db, env, tokens, registry);
          String actor = "entra-" + T + "-" + MEMBER;
          assertEquals(Map.of(), workflow.context(actor).get("requestTypes"));
          owner.createStatement().execute("LISTEN workbench_rbac_changed");
          mvc.perform(patch(path + "/reviewer").requestAttr("user", root).requestAttr("requestId", "request-type-fixture")
              .contentType("application/json").content(Json.encode(read)))
              .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
          var notification = owner.unwrap(PGConnection.class).getNotifications(5000);
          assertEquals("workbench_rbac_changed", notification[0].getName());
          assertStatus(409, () -> service.update(root, "fixture", "reviewer", read));
          assertEquals(Map.of(), role(service, user(OTHER, ROOT), "reviewer").get("grants"));

          var approver = role(service, root, "approver");
          service.update(root, "fixture", "approver", body(approver.get("version"), Map.of("PIF_ORDER", "WRITE", "APPROVAL", "READ")));
          var expected = Map.of("PIF_ORDER", "WRITE", "OTHER", "WRITE", "APPROVAL", "READ",
              "1A", "READ", "_B", "WRITE", longestCode, "READ");
          cache.start();
          ModuleAccessPostgresTest.await(cache::ready);
          var withoutCases = workflow.context(actor);
          assertEquals(Map.of(), withoutCases.get("requestTypes"));
          assertEquals(List.of("approver", "reviewer"), withoutCases.get("roles"));

          var cases = ModuleAccessPostgresTest.item(moduleAccess, root, "cases");
          moduleAccess.update(root, "cases-enable", "cases",
              ModuleAccessPostgresTest.body(cases.get("version"), List.of("reviewer")));
          ModuleAccessPostgresTest.await(() -> expected.equals(workflow.context(actor).get("requestTypes")));
          for (String action : List.of("context", "identity")) {
            var context = Json.object(workflow.lookup(key, "Bearer fixture-token", Json.map("action", action, "actor", actor)));
            assertEquals(actor, context.get("actor"));
            assertEquals(List.of("approver", "reviewer"), context.get("roles"));
            assertEquals(List.of(), context.get("groups"));
            assertEquals(expected, context.get("requestTypes"));
          }
          cases = ModuleAccessPostgresTest.item(moduleAccess, root, "cases");
          moduleAccess.update(root, "cases-disable", "cases",
              ModuleAccessPostgresTest.body(cases.get("version"), List.of("admin")));
          ModuleAccessPostgresTest.await(() -> Map.of().equals(workflow.context(actor).get("requestTypes")));
          assertEquals(Map.of(), Json.object(workflow.lookup(key, "Bearer fixture-token", Json.map("action", "identity"))).get("requestTypes"));
          assertEquals(1L, db.query("entra_access", """
            SELECT count(*) AS n FROM rbac.access_audit_events
            WHERE request_id='request-type-fixture' AND actor_object_id=$1::uuid
              AND change_reason='Synthetic request type change'
              AND (before_data->'request_type_access_rules') IS DISTINCT FROM (after_data->'request_type_access_rules')
            """, ROOT).getFirst().get("n"));

          var current = role(service, root, "reviewer");
          assertNotNull(current.get("updatedAt"));
          assertEquals(read.get("grants"), current.get("grants"));
          MigrateModuleAccess.migrate(owner);
          MigrateModuleAccess.migrateRequestTypeAccess(owner);
          assertEquals(current, role(service, root, "reviewer"));
          service.update(root, "fixture", "reviewer", body(current.get("version"), Map.of()));
          assertEquals(Map.of(), role(service, root, "reviewer").get("grants"));
          assertStatus(409, () -> service.update(root, "fixture", "reviewer", read));
          assertEquals(false, db.query("entra_access", "SELECT jsonb_exists(request_type_access_rules,'reviewer') AS present FROM rbac.sync_state WHERE tenant_id=$1::uuid", T).getFirst().get("present"));
          db.update("entra_access", "UPDATE rbac.users SET is_suspended=true,suspension_reason='Synthetic test suspension' WHERE tenant_id=$1::uuid AND id=$2::uuid", T, MEMBER);
          assertStatus(403, () -> workflow.lookup(key, null, Json.map("action", "context", "actor", actor)));
          assertStatus(403, () -> workflow.lookup(key, "Bearer fixture-token", Json.map("action", "identity")));
          var approverWithGrants = role(service, root, "approver");
          service.update(root, "fixture", "approver", body(approverWithGrants.get("version"), Map.of()));
          assertEquals(Map.of(), db.query("entra_access",
              "SELECT request_type_access_rules FROM rbac.sync_state WHERE tenant_id=$1::uuid", T).getFirst().get("request_type_access_rules"));
          assertStatus(409, () -> service.update(root, "fixture", "reviewer", read));

          owner.createStatement().execute("SET ROLE workbench_rbac_manager");
          owner.createStatement().execute("UPDATE rbac.sync_state SET request_type_access_rules='{}' WHERE false");
          owner.createStatement().execute("RESET ROLE");
          assertEquals("23514", assertThrows(SQLException.class, () -> owner.createStatement()
              .execute("UPDATE rbac.sync_state SET request_type_access_rules='[]'")).getSQLState());
        } finally { cache.close(); db.close(); }
      } finally {
        admin.createStatement().execute("DROP DATABASE " + name + " WITH (FORCE)");
        if (createdManager) admin.createStatement().execute("DROP ROLE workbench_rbac_manager");
      }
    }
  }

  private static User user(String tenant, String oid) {
    return new User("entra", oid, "Synthetic", null, List.of("superadmin"), Map.of("tid", tenant, "oid", oid), "fixture");
  }

  private static Map<String,Object> role(RequestTypeAccessService service, User user, String code) {
    return Json.objects(Json.object(service.list(user)).get("roles")).stream()
        .filter(row -> code.equals(row.get("code"))).findFirst().orElseThrow();
  }

  private static Map<String,Object> body(Object version, Object grants) {
    return Json.map("version", version, "grants", grants, "auditNote", "Synthetic request type change");
  }

  private static void assertStatus(int expected, Runnable action) {
    assertEquals(expected, assertThrows(ApiException.class, action::run).status);
  }
}
