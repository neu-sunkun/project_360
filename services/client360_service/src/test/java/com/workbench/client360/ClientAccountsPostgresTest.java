package com.workbench.client360;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;

import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Synthetic fixtures in a disposable database only; never writes to the real gold database. */
@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class ClientAccountsPostgresTest {
  @Test
  void allGroupsTypesAndStatusesAreSearchableAndCategoriesAndPagingStillWork() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name = "wb_client_it_" + UUID.randomUUID().toString().replace("-", "");
    String[] credentials = uri.getUserInfo().split(":", 2);
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String fixture = "postgresql://" + uri.getRawUserInfo() + "@" + uri.getHost() + ":"
        + uri.getPort() + "/" + name;
    try (Connection admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("create database \"" + name + "\"");
      try {
        try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
          setup.createStatement().execute("""
              create schema ca;
              create table ca.dim_customer(customer_id integer, name text, id_number text);
              create table ca.dim_dealer(dealer_code text, name text);
              create table ca.dim_account(account_id integer, customer_id integer,
                account_number text, account_name text, id_number text, account_status text,
                account_group_code text, account_type_code text, account_category text, customer_category_code text,
                base_currency text, date_account_open date, dealer_code text);
              insert into ca.dim_customer values (1, 'Fixture Client', 'FIXTURE-ID');
              insert into ca.dim_account(account_id,customer_id,account_number,account_name,
                account_group_code,account_type_code,account_category,customer_category_code,account_status) values
                (101,1,'SYN001','Fixture Equity','IEQTY','CASH','CORPORATION','INDIVIDUAL','ACTIVE'),
                (102,1,'SYN002','Fixture Corporate','CEQTY','CASH','INDIVIDUAL','TRUSTEE','CLOSED'),
                (103,1,'SYN003','Fixture BD','BDQTY','CASH','INDIVIDUAL','INDIVIDUAL','SUSPENDED'),
                (104,1,'SYN004','Fixture Margin','MARGIN','MARGIN','MARGIN','JOINT ACCOUNT','CLOSED'),
                (105,null,'SYN005','Fixture Other','MARGIN',null,'OTHER','STOCK ACCOUNT',null),
                (106,1,'SYN006','Fixture No Group',null,'CASH','NO-GROUP','INDIVIDUAL','ACTIVE');
              """);
        }
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map("CENTRALISED_ADDRESS_DATABASE_URL", fixture)));
        Database db = new Database(new Env(env));
        try {
          ClientRepository clients = new ClientRepository(db);
          Map<String, Object> all = Json.object(clients.list(Map.of("sort", "accountNumber")));
          List<Map<String, Object>> rows = Json.objects(all.get("items"));
          assertEquals(List.of("101", "102", "103", "104", "105"),
              rows.stream().map(row -> row.get("accountId")).toList());
          assertNull(rows.getLast().get("clientId"), "Unmatched customer joins must not exclude accounts");
          assertFalse((Boolean) all.get("hasNext"));
          assertEquals(List.of("CORPORATION", "INDIVIDUAL", "JOINT"), clients.categories());
          Map<String, Object> found = Json.object(clients.list(Map.of("search", "SYN004", "accountCategory", "JOINT")));
          assertEquals("104", Json.objects(found.get("items")).getFirst().get("accountId"));
          Map<String, Object> page = Json.object(clients.list(Map.of("sort", "accountNumber", "page", "1", "size", "2")));
          assertEquals(List.of("103", "104"), Json.objects(page.get("items")).stream().map(row -> row.get("accountId")).toList());
          assertTrue((Boolean) page.get("hasNext"));
          assertTrue((Boolean) page.get("hasPrevious"));

          assertEquals(false, Json.object(clients.list(Map.of())).get("recencyAvailable"));
          var missingHistory = assertThrows(ApiException.class, () -> new GoldHistory(db).account("101", 0));
          assertEquals(503, missingHistory.status);
          assertEquals(false, db.status("gold").get("connected"));
          assertEquals(false, db.status("centralised_address").get("connected"));
          try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
            setup.createStatement().execute("""
                create table ca.source_sync(source text, completed_at timestamptz, row_counts jsonb);
                insert into ca.source_sync values ('gold','2026-12-03T01:00:00Z','{"dim_account":6}');
                create table ca."Account_Segregation_Code_Mapping"("Clino" text, "SubCode" text);
                create table ca."Account_Segregation_Type"("CategoryCode" text, "CategoryName" text);
                insert into ca."Account_Segregation_Type" values ('A','Exact'),('B','Fallback');
                insert into ca."Account_Segregation_Code_Mapping" values
                  ('000301','A'),('000301','C'),('301','B'),('302','B');
                create table ca.account_deltas(run_id bigint, account_id integer,
                  account_number text, change_kind text, changed_fields text[], observed_at timestamptz,
                  old_values jsonb, new_values jsonb);
                insert into ca.account_deltas values
                (1,101,'SYN001','CHANGED',array['account_status','customer_name','customer_company_address','customer_id_number'],
                  '2026-12-02T01:00:00Z',
                  '{"customer_id":1,"account_status":"CLOSED","customer_id_number":"PRIVATE","customer_company_address":"1 Fixture Road"}',
                  '{"customer_id":1,"account_status":"ACTIVE","customer_name":"Fixture Name","customer_id_number":"PRIVATE-NEW","customer_company_address":"2 Fixture Road"}'),
                (1,102,'SYN002','CHANGED',array['customer_name','customer_id_number'],
                  '2026-12-02T01:00:00Z','{"customer_id":1}','{"customer_id":1}'),
                (1,999,'SYN999','CHANGED',array['customer_id','customer_name'],
                  '2026-12-02T01:00:00Z','{"customer_id":1}','{"customer_id":2}'),
                (2,105,'SYN005','ADDED',array['account_number'],
                  '2026-12-03T01:00:00Z',null,'{"customer_id":null}'),
                (2,101,'SYN001','CHANGED',array['customer_company_address'],
                  '2026-12-03T01:00:00Z','{"customer_id":3,"customer_company_address":"Former address"}',
                  '{"customer_id":3,"customer_company_address":"Former client address after change"}');
                """);
          }
          var recent = clients.list(Map.of());
          assertEquals(true, recent.get("recencyAvailable"));
          assertEquals("2026-12-03T01:00:00Z", db.status("gold").get("lastSyncedAt"));
          assertEquals(6, Json.object(db.status("gold").get("rowCounts")).get("dim_account"));
          assertEquals(true, db.status("centralised_address").get("connected"));
          assertEquals("A - Exact; C - Description unavailable", clients.segregation("000301"));
          assertEquals("B - Fallback", clients.segregation("000302"));
          assertNull(clients.segregation(" "));
          assertNull(clients.segregation("UNKNOWN"));
          var readOnly = assertThrows(Database.DatabaseFailure.class, () -> db.transaction(
              "centralised_address", true, session -> session.update("delete from ca.dim_account")));
          assertEquals("25006", readOnly.code);
          var sorted = Json.objects(recent.get("items"));
          assertEquals("105", sorted.getFirst().get("accountId"));
          assertTrue(sorted.subList(1, 5).stream()
              .allMatch(row -> "2026-12-02T01:00:00Z".equals(row.get("lastUpdatedAt"))));

          GoldHistory history = new GoldHistory(db);
          var accountEvents = Json.objects(Json.object(history.account("101", 0)).get("items"));
          assertEquals(List.of("2", "1"), accountEvents.stream().map(event -> event.get("runId")).toList());
          var changes = Json.objects(accountEvents.getLast().get("changes"));
          assertEquals(List.of(
              Json.map("field", "account_status", "before", "CLOSED", "after", "ACTIVE"),
              Json.map("field", "customer_name", "before", null, "after", "Fixture Name"),
              Json.map("field", "customer_company_address", "before", "1 Fixture Road", "after", "2 Fixture Road"),
              Json.map("field", "customer_id_number", "before", "PRIVATE", "after", "PRIVATE-NEW")), changes);
          assertEquals(List.of(
              Json.map("field", "customer_company_address", "before", "Former address", "after", "Former client address after change")),
              accountEvents.getFirst().get("changes"));

          var groups = Json.objects(Json.object(history.client("1", 0)).get("items"));
          assertEquals(1, groups.size(), "This client must not inherit events from a previous owner");
          var group = groups.getFirst();
          assertEquals(List.of("customer_name", "customer_company_address", "customer_id_number"), group.get("profileFields"));
          var affected = Json.objects(group.get("accounts"));
          assertEquals(List.of("101", "102", "999"), affected.stream().map(row -> row.get("accountId")).toList());
          assertEquals(List.of("account_status"), affected.getFirst().get("fields"));
          assertEquals("UNLINKED", affected.getLast().get("kind"));
          assertEquals(List.of(), affected.getLast().get("fields"));

          try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
            setup.createStatement().execute("""
                alter table ca.dim_account
                  add joint_account_customer_id_linkage_1 integer, add joint_account_customer_id_linkage_2 integer,
                  add title text, add id_type text, add id_issuing_country text, add id_expired_date date,
                  add nationality text, add residence_country text, add email text, add mobile_phone text,
                  add home_phone text, add office_phone text, add fax text, add correspondence_method text,
                  add correspondence_address text, add correspondence_postal_code text, add correspondence_state text,
                  add correspondence_country text, add position_account_indicator boolean, add margin_indicator text,
                  add master_flag boolean, add act_as_principal boolean, add institution_flag boolean,
                  add special_code text, add special_indicator_1 text, add special_indicator_2 text,
                  add ownership_category_code text, add capacity text, add segregation text, add relationship text;
                alter table ca.dim_customer
                  add customer_key text, add title text, add id_type text, add id_issuing_country text, add id_expiry_date date,
                  add date_of_birth date, add country_of_birth text, add nationality text, add pr_status text,
                  add residence_country text, add gender text, add marital_status text, add residential_address text,
                  add residential_postal_code text, add residential_state text, add residential_country text,
                  add email text, add mobile_phone text, add home_phone text, add office_phone text, add fax text;
                alter table ca.dim_dealer
                  add title text, add is_active boolean, add email text, add office_phone text, add mobile_phone text,
                  add address text, add postal_code text, add state text, add country text, add oic_name text,
                  add oic_code text, add ed_name text;
                insert into ca.dim_customer(customer_id,name,id_number) values
                  (2,'Second Applicant','SECOND-ID'),(3,'Third Applicant','THIRD-ID');
                insert into ca.dim_account(account_id,customer_id,account_number,account_name,account_category,customer_category_code,
                  account_group_code,joint_account_customer_id_linkage_1,joint_account_customer_id_linkage_2,email)
                values (301,1,'000301','Joint fixture','INDIVIDUAL','JOINT ACCOUNT','IEQTY',2,3,'main@example.invalid'),
                       (302,1,'000302','Duplicate link fixture','INDIVIDUAL','JOINT ACCOUNT','IEQTY',1,999,null);
                create schema gold;
                create schema gold_changes;
                create schema app_meta;
                create view gold.dim_account as select * from ca.dim_account;
                create view gold.dim_customer as select * from ca.dim_customer;
                create view gold.dim_dealer as select * from ca.dim_dealer;
                create view gold_changes.account_deltas as select * from ca.account_deltas;
                create view app_meta.source_sync as select * from ca.source_sync;
                """);
          }
          var joint = clients.account("301");
          assertEquals(List.of(
              Json.map("clientId", "1", "fullName", "Fixture Client", "applicantNumber", 1),
              Json.map("clientId", "2", "fullName", "Second Applicant", "applicantNumber", 2),
              Json.map("clientId", "3", "fullName", "Third Applicant", "applicantNumber", 3)),
              joint.get("linkedClients"));
          assertEquals(1, Json.objects(clients.account("302").get("linkedClients")).size());
          assertNull(clients.account("101").get("linkedClients"));
          for (String applicantId : List.of("1", "2", "3")) {
            var profile = clients.client(applicantId, false);
            assertEquals(applicantId, profile.get("clientId"));
            assertEquals(1L, Json.objects(profile.get("accounts")).stream()
                .filter(linked -> "301".equals(linked.get("accountId"))).count());
          }
          var second = clients.client("2", false);
          assertEquals("Second Applicant", second.get("fullName"));
          assertEquals("SECOND-ID", second.get("idNumber"));
          assertNull(second.get("email"), "A joint-only profile must not inherit the main applicant's contact");
          assertEquals("1", clients.client("301", true).get("clientId"));
          verifyLocalGoldRouting(fixture, clients, history);
        } finally {
          db.close();
        }
      } finally {
        admin.createStatement().execute("drop database \"" + name + "\" with (force)");
      }
    }
  }

  private static void verifyLocalGoldRouting(String fixture, ClientRepository hosted, GoldHistory hostedHistory) {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
        "CENTRALISED_ADDRESS_DATABASE_URL", fixture, "GOLD_DATABASE_URL", fixture)));
    var direct = new Database(new Env(environment));
    try {
      var accounts = new ClientRepository(direct);
      assertNotSame(direct.pool("gold"), direct.pool("centralised_address"));
      assertEquals("Gold", direct.status("gold").get("message"));
      assertEquals(hosted.account("301"), accounts.account("301"));
      assertEquals(hostedHistory.account("101", 0), new GoldHistory(direct).account("101", 0));
    } finally {
      direct.close();
    }
  }
}
