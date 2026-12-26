package com.workbench.notification;

import static com.workbench.notification.WorkflowSubmissionsTest.*;
import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.rbac.RbacService;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class WorkflowSubmissionsPostgresTest {
  @Test void recipientsUseEffectiveTenantRolesAndLocalReceiptsSurviveClear() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String[] credentials = uri.getUserInfo().split(":", 2);
    String database = "wb_submissions_" + UUID.randomUUID().toString().replace("-", "");
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    try (var admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("create database " + database);
      try {
        String url = "postgresql://" + uri.getRawUserInfo() + "@" + uri.getHost() + ":" + uri.getPort() + "/" + database;
        Env env = new Env(new MockEnvironment().withProperty("ENTRA_TENANT_ID", TENANT)
            .withProperty("ENTRA_ACCESS_DATABASE_URL", url).withProperty("NOTIFICATION_STORE_URL", url));
        try (var connection = DriverManager.getConnection(jdbc + database, credentials[0], credentials[1])) {
          connection.createStatement().execute(Resources.text("rbac-schema.sql")
              .replace("\uFEFF", "").replaceAll("(?m)^\\\\.*$", ""));
          connection.createStatement().execute(Resources.text("sql/rbac-freshness-policy.sql"));
        }
        var db = new Database(env);
        try {
          db.update("notifications", Resources.text("sql/workflow-watches.sql"));
          exercise(db, env);
        } finally { db.close(); }
      } finally { admin.createStatement().execute("drop database " + database + " with (force)"); }
    }
  }

  private static void exercise(Database db, Env env) {
    String direct = "20000000-0000-0000-0000-00000000000a";
    String group = "20000000-0000-0000-0000-00000000000b";
    String denied = "20000000-0000-0000-0000-00000000000c";
    String disabled = "20000000-0000-0000-0000-00000000000d";
    String decision = "20000000-0000-0000-0000-00000000000e";
    String otherTenant = "10000000-0000-0000-0000-000000000002";
    db.update("entra_access", "insert into rbac.sync_state(tenant_id,last_successful_sync_at) values($1::uuid,now()),($2::uuid,now())", TENANT, otherTenant);
    for (String oid : List.of(direct, group, denied, disabled, decision))
      db.update("entra_access", "insert into rbac.users(tenant_id,id,entra_object_id,account_enabled) values($1::uuid,$2::uuid,$2::uuid,$3)", TENANT, oid, !disabled.equals(oid));
    db.update("entra_access", "insert into rbac.users(tenant_id,id,entra_object_id,account_enabled) values($1::uuid,$2::uuid,$2::uuid,true)", otherTenant, disabled);
    for (String tenant : List.of(TENANT, otherTenant))
      db.update("entra_access", "insert into rbac.roles(tenant_id,code,display_name) values($1::uuid,'workflow-publisher','Workflow publisher'),($1::uuid,'decision-publisher','Decision publisher')", tenant);
    UUID groupId = UUID.randomUUID();
    db.update("entra_access", "insert into rbac.groups(tenant_id,id,source,display_name) values($1::uuid,$2,'LOCAL','Fixture group')", TENANT, groupId);
    for (String oid : List.of(group, denied, disabled))
      db.update("entra_access", "insert into rbac.memberships(tenant_id,group_id,user_id,source) values($1::uuid,$2,$3::uuid,'LOCAL')", TENANT, groupId, oid);
    db.update("entra_access", """
        insert into rbac.role_assignments(tenant_id,role_id,group_id,effect,reason,created_by_object_id,updated_by_object_id)
        select tenant_id,id,$2,'GRANT','Fixture',$3::uuid,$3::uuid from rbac.roles where tenant_id=$1::uuid and code='workflow-publisher'
        """, TENANT, groupId, direct);
    assign(db, TENANT, direct, "workflow-publisher", "GRANT");
    assign(db, TENANT, denied, "workflow-publisher", "DENY");
    assign(db, otherTenant, disabled, "workflow-publisher", "GRANT");

    var rbac = new RbacService(db, env);
    var inbox = new Notifications(db, new ModuleRegistry(env));
    var watches = new WorkflowWatches(db, inbox, rbac);
    assertEquals(List.of("entra:" + direct, "entra:" + group),
        rbac.publisherRecipients("workflow-publisher", List.of("entra-" + otherTenant + "-" + direct)));
    var workflow = event("WORKFLOW");
    workflow.put("excludedActors", List.of("entra-" + TENANT + "-" + direct.toUpperCase(Locale.ROOT)));
    var notice = new ArrayList<String>();
    var unsubscribe = inbox.subscribe("entra:" + group, () -> notice.add("changed"));
    assertEquals(1, watches.receiveSubmission(workflow));
    assertEquals(List.of("changed"), notice);
    unsubscribe.run();
    var decisionEvent = event("DECISION");
    var unavailable = assertThrows(ApiException.class, () -> watches.receiveSubmission(decisionEvent));
    assertEquals(503, unavailable.status);
    assertEquals("Workflow submission temporarily unavailable", unavailable.getMessage());
    assertTrue(db.query("notifications",
        "select 1 from workbench_workflow_submission_receipts where event_id=$1::uuid",
        decisionEvent.get("eventId")).isEmpty());
    assign(db, TENANT, decision, "decision-publisher", "GRANT");
    assertEquals(1, watches.receiveSubmission(decisionEvent));
    assertEquals(0, watches.receiveSubmission(decisionEvent));

    User groupPublisher = user(group, "workflow-publisher");
    User decisionPublisher = user(decision, "decision-publisher");
    Map<String, Object> workflowRow = Json.objects(inbox.list(groupPublisher, 1, 0)).getFirst();
    Map<String, Object> decisionRow = Json.objects(inbox.list(decisionPublisher, 1, 0)).getFirst();
    assertEquals("admin-workflows", workflowRow.get("source"));
    assertEquals("workflow-submission", workflowRow.get("eventType"));
    assertEquals("decision-submission", decisionRow.get("eventType"));
    assertEquals("Workflow awaiting publication: Synthetic definition", workflowRow.get("title"));
    assertEquals("Decision table awaiting publication: Synthetic definition", decisionRow.get("title"));
    assertEquals("Revision R2 was submitted for publication. Open it to review.", workflowRow.get("preview"));
    assertEquals("/workflow/workflows/" + workflow.get("definitionId") + "/edit", workflowRow.get("targetPath"));
    assertTrue(Json.array(inbox.list(user(direct, "workflow-publisher"), 30, 0)).isEmpty());

    for (var row : List.of(workflowRow, decisionRow)) {
      boolean isWorkflow = row == workflowRow;
      User opposite = user(isWorkflow ? group : decision, isWorkflow ? "decision-publisher" : "workflow-publisher");
      assertTrue(Json.array(inbox.list(opposite, 30, 0)).isEmpty());
      assertEquals(0, Json.object(inbox.summary(opposite)).get("unreadCount"));
      assertNull(inbox.mark(opposite, Json.text(row.get("id"))));
      assertEquals(0, inbox.markAll(opposite));
      assertEquals(0, inbox.clear(opposite));
      assertEquals(1, Json.object(inbox.summary(isWorkflow ? groupPublisher : decisionPublisher)).get("unreadCount"));
      assertNotNull(inbox.mark(isWorkflow ? groupPublisher : decisionPublisher, Json.text(row.get("id"))));
    }
    assertEquals(1, inbox.clear(groupPublisher));
    assign(db, TENANT, decision, "workflow-publisher", "GRANT");
    assertEquals(0, watches.receiveSubmission(workflow));
    assertTrue(Json.array(inbox.list(groupPublisher, 30, 0)).isEmpty());
    assertEquals(1, Json.array(inbox.list(user(decision, "workflow-publisher", "decision-publisher"), 30, 0)).size());

    db.update("entra_access", """
        insert into rbac.users(tenant_id,entra_object_id,account_enabled)
        select $1::uuid,('30000000-0000-0000-0000-'||lpad(i::text,12,'0'))::uuid,true from generate_series(1,505) i
        """, TENANT);
    db.update("entra_access", """
        insert into rbac.memberships(tenant_id,group_id,user_id,source)
        select tenant_id,$2,id,'LOCAL' from rbac.users where tenant_id=$1::uuid and entra_object_id::text like '30000000-%'
        """, TENANT, groupId);
    var capped = rbac.publisherRecipients("workflow-publisher", List.of("entra-" + TENANT + "-" + direct));
    assertEquals(500, capped.size());
    assertEquals("entra:" + group, capped.getFirst());
    assertEquals("entra:30000000-0000-0000-0000-000000000498", capped.getLast());
  }

  private static void assign(Database db, String tenant, String oid, String role, String effect) {
    db.update("entra_access", """
        insert into rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id)
        select tenant_id,id,$2::uuid,$4,'Fixture',$2::uuid,$2::uuid from rbac.roles where tenant_id=$1::uuid and code=$3
        """, tenant, oid, role, effect);
  }

  private static User user(String oid, String... roles) {
    return new User("entra", oid, "Fixture", null, List.of(roles), Map.of("tid", TENANT), "fixture");
  }
}
