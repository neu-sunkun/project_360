package com.workbench;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.pdpa.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Only a generated disposable database is written. Never uses real consent records. */
@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class PdpaPostgresTest {
  @Test
  void familyCrudRevisionAuditRollbackAndSingaporeDates() throws Exception {
    String original = System.getenv("JAVA_TEST_DATABASE_URL");
    URI uri = URI.create(original);
    String name = "wb_java_it_" + UUID.randomUUID().toString().replace("-", "");
    String[] credentials = uri.getUserInfo().split(":", 2);
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String fixture =
        "postgresql://"
            + uri.getRawUserInfo()
            + "@"
            + uri.getHost()
            + ":"
            + uri.getPort()
            + "/"
            + name;
    try (Connection admin =
        DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("CREATE DATABASE \"" + name + "\"");
      Database database = null;
      try {
        StandardEnvironment environment = new StandardEnvironment();
        environment
            .getPropertySources()
            .addFirst(
                new MapPropertySource(
                    "fixture",
                    Json.map("PDPA_DATABASE_URL", fixture, "GOLD_DATABASE_URL", fixture)));
        database = new Database(new Env(environment));
        String ddl = Resources.text("sql/pdpa-schema.sql");
        try (Connection connection =
            DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
          connection.createStatement().execute(ddl);
          connection.createStatement().execute(Resources.text("sql/pdpa-notification-outbox.sql"));
          connection
              .createStatement()
              .execute(
                  "create schema pdpa_daily; create view pdpa_daily.verified_joint_applicant as"
                      + " select null::text account_number,null::integer applicant_index,null::integer gold_customer_id where false;"
                      + " create schema gold; create table gold.dim_customer(customer_id integer,name"
                      + " text,id_number text); create table gold.dim_account(account_id"
                      + " integer,account_number text,account_name text,customer_id"
                      + " integer,id_number text,account_category text,account_group_code"
                      + " text,account_status text,customer_category_code text); insert into gold.dim_customer values"
                      + " (1,'Fixture Client','FIXTURE-NRIC'),(2,'Other Fixture','OTHER-NRIC');"
                      + " insert into gold.dim_account(account_id,account_number,account_name,customer_id,id_number,customer_category_code,account_group_code,account_status) values (101,'SYN0001','Fixture"
                      + " One',1,'FIXTURE-NRIC','INDIVIDUAL','IEQTY','ACTIVE'),(102,'SYN0002','Fixture"
                      + " Two',1,'FIXTURE-NRIC','INDIVIDUAL','CEQTY','ACTIVE'),(103,'SYN0003','Closed"
                      + " Fixture',1,'FIXTURE-NRIC','INDIVIDUAL','IEQTY','CLOSED'),(104,'SYN0004','Other"
                      + " Fixture',2,'OTHER-NRIC','INDIVIDUAL','IEQTY','ACTIVE'); insert into"
                      + " cars.pdpa_clients(clino,nric,phoneind,text_messageind,faxind,applicantindex)"
                      + " values"
                      + " ('SYN0002','FIXTURE-NRIC',0,0,0,1),('SYN0003','FIXTURE-NRIC',0,0,0,1),('SYN0004','OTHER-NRIC',0,0,0,1)");
        }
        AuditRepository audit = new AuditRepository(database);
        PdpaRepository pdpa = new PdpaRepository(database, audit);
        User user =
            new User(
                "fixture",
                "fixture-subject",
                "Fixture Operator",
                "fixture@example.invalid",
                List.of("sup"),
                Json.map(),
                "fixture-session");
        assertEquals(1, Json.array(Json.object(pdpa.related("101", Map.of())).get("items")).size());
        Map<String, Object> body =
            Json.map(
                "accountId",
                "101",
                "consentDate",
                "2026-10-12",
                "phone",
                "Yes",
                "textMessage",
                "No",
                "fax",
                "Yes",
                "remark",
                "Fixture creation");
        Map<String, Object> created = Json.object(pdpa.create(body, user));
        assertEquals(
            1L,
            ((Number)
                    database
                        .query(
                            "pdpa", "select count(*) as total from cars.pdpa_notification_outbox")
                        .getFirst()
                        .get("total"))
                .longValue());
        assertEquals(1, Json.object(created.get("batch")).get("createdRecords"));
        assertEquals(1, Json.object(created.get("batch")).get("updatedRecords"));
        assertEquals("Yes", created.get("phoneIndicatorLabel"));
        assertEquals("Fixture Operator", created.get("updatedBy"));
        assertNull(created.get("updatedDate"));
        assertEquals(
            2,
            ((Number)
                    database
                        .query("pdpa", "select count(*) as total from cars.pdpa_audit_log")
                        .getFirst()
                        .get("total"))
                .intValue());
        assertEquals(
            "Fixture Operator",
            database
                .query("pdpa", "select actor_username from cars.pdpa_audit_log limit 1")
                .getFirst()
                .get("actor_username"));
        Map<String, Object> update =
            Json.map(
                "accountNumber",
                "SYN0001",
                "applicantIndex",
                1,
                "revision",
                created.get("revision"),
                "consentDate",
                "2026-10-11",
                "phone",
                "No",
                "textMessage",
                "Yes",
                "fax",
                "No",
                "remark",
                "Fixture update");
        Map<String, Object> changed = Json.object(pdpa.update(update, user));
        assertEquals("Fixture Operator", changed.get("updatedBy"));
        assertEquals(
            2L,
            ((Number)
                    database
                        .query(
                            "pdpa", "select count(*) as total from cars.pdpa_notification_outbox")
                        .getFirst()
                        .get("total"))
                .longValue());
        assertEquals(2, Json.object(changed.get("batch")).get("updatedRecords"));
        assertEquals(
            java.time.LocalDate.now(java.time.ZoneId.of("Asia/Singapore"))
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")),
            changed.get("updatedDate"));
        assertThrows(ApiException.class, () -> pdpa.update(update, user));
        Database active = database;
        active.update(
            "pdpa",
            "create function cars.reject_audit() returns trigger language plpgsql as 'begin raise"
                + " exception ''synthetic audit failure''; end'; create trigger"
                + " reject_fixture_audit before insert on cars.pdpa_audit_log for each row execute"
                + " function cars.reject_audit()");
        Map<String, Object> rollback = new LinkedHashMap<>(update);
        rollback.put("revision", changed.get("revision"));
        rollback.put("remark", "Must rollback");
        assertThrows(RuntimeException.class, () -> pdpa.update(rollback, user));
        assertEquals(
            2L,
            ((Number)
                    database
                        .query(
                            "pdpa", "select count(*) as total from cars.pdpa_notification_outbox")
                        .getFirst()
                        .get("total"))
                .longValue(),
            "failed audit must not enqueue a notification");
        assertEquals("Fixture update", pdpa.existing("SYN0001", 1, false).get("remark"));
        active.update("pdpa", "drop trigger reject_fixture_audit on cars.pdpa_audit_log");
        Map<String, Object> selection =
            Json.map(
                "accountNumber",
                "SYN0001",
                "applicantIndex",
                1,
                "revision",
                changed.get("revision"));
        Map<String, Object> preview = Json.object(pdpa.preview(selection, true));
        assertEquals(3, preview.get("recordCount"));
        selection.put("scopeRevision", preview.get("scopeRevision"));
        selection.put("confirmed", true);
        assertEquals(3, Json.object(pdpa.delete(selection, user)).get("deletedRecords"));
        assertTrue(database.query("pdpa",
            "select actor_username,actor_subject from cars.pdpa_audit_log").stream()
            .allMatch(row -> "Fixture Operator".equals(row.get("actor_username"))
                && "fixture-subject".equals(row.get("actor_subject"))));
        assertEquals(
            3L,
            ((Number)
                    database
                        .query(
                            "pdpa", "select count(*) as total from cars.pdpa_notification_outbox")
                        .getFirst()
                        .get("total"))
                .longValue());
        assertEquals(
            1,
            ((Number)
                    active
                        .query("pdpa", "select count(*) as total from cars.pdpa_clients")
                        .getFirst()
                        .get("total"))
                .intValue());
        assertEquals(
            7,
            ((Number)
                    active
                        .query("pdpa", "select count(*) as total from cars.pdpa_audit_log")
                        .getFirst()
                        .get("total"))
                .intValue());
        assertNotNull(
            audit.preview(
                Json.map(
                    "action",
                    "DELETE",
                    "endDate",
                    java.time.LocalDate.now(java.time.ZoneId.of("Asia/Singapore")).toString())));
      } finally {
        if (database != null) database.close();
        if (!name.matches("wb_java_it_[a-f0-9]{32}"))
          throw new IllegalStateException("Unsafe fixture name");
        admin.createStatement().execute("DROP DATABASE \"" + name + "\"");
      }
    }
  }
}
