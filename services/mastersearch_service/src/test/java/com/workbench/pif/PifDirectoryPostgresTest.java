package com.workbench.pif;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Writes only generated fixtures in a disposable database, never real gold data. */
@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class PifDirectoryPostgresTest {
  @Test
  void dealerEmailAndAccountOwnerLookupsAgainstGoldShapedFixtures() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name = "wb_pif_it_" + UUID.randomUUID().toString().replace("-", "");
    String[] credentials = uri.getUserInfo().split(":", 2);
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String fixture = "postgresql://" + uri.getRawUserInfo() + "@" + uri.getHost() + ":" + uri.getPort() + "/" + name;
    try (Connection admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("create database \"" + name + "\"");
      try {
        try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
          setup.createStatement().execute("""
              create schema gold;
              create table gold.dim_dealer(dealer_code text,name text,title text,is_active boolean,email text,
                office_phone text,mobile_phone text,tr_user_id text);
              create table gold.dim_account(account_id bigint,account_number text,account_name text,account_status text,
                account_group_code text,dealer_code text,customer_id integer,email text);
              insert into gold.dim_dealer(dealer_code,name,is_active,email,mobile_phone) values
                ('T123','Fixture TR',true,'Shared.Desk@Example.invalid','1111'),
                ('E001','Fixture EAM',true,'shared.desk@example.invalid',null),
                ('T900','Inactive TR',false,'SHARED.DESK@EXAMPLE.INVALID',null),
                ('T123','Duplicate row',null,'shared.desk@example.invalid',null),
                ('T777','Other TR',true,'other@example.invalid',null),
                ('T555','Null status',null,'nullstatus@example.invalid',null),
                (null,'No code',true,'shared.desk@example.invalid',null),
                ('T501','Alias short inactive',false,'Fixture.Alias.One@UOBKH.COM',null),
                ('T501','Alias long active',true,'fixture.alias.one@uobkayhian.com',null),
                ('E501','Long-domain-only EAM',true,'fixture.alias.one@uobkayhian.com',null),
                ('T502','Alias inactive',false,'fixture.alias.one@uobkh.com',null),
                ('T502','Alias null status',null,'fixture.alias.one@uobkayhian.com',null),
                ('T503','Different local part',true,'fixture.alias.other@uobkh.com',null),
                ('T504','Unrelated domain',true,'fixture.alias.one@example.invalid',null),
                ('T505','Subdomain',true,'fixture.alias.one@sub.uobkh.com',null),
                ('T506','Domain suffix attack',true,'fixture.alias.one@uobkh.com.evil.invalid',null),
                ('T507','Malformed stored email',true,'fixture.alias.one@uobkh.com@evil.invalid',null);
              update gold.dim_dealer set tr_user_id='000007' where dealer_code in ('T123','E001','T900');
              update gold.dim_dealer set tr_user_id='000009' where dealer_code='T555';
              insert into gold.dim_dealer(dealer_code,name,is_active,tr_user_id) values
                ('T990','Different unpadded ID',true,'7'),
                (null,'Missing dealer code',true,'000007'),
                ('','Blank dealer code',true,'000007');
              insert into gold.dim_dealer(dealer_code,name,is_active,tr_user_id)
                select 'T-BULK-'||lpad(i::text,3,'0'),'Fixture bulk dealer',true,'000010'
                  from generate_series(1,65) i;
              insert into gold.dim_account(account_id,account_number,account_name,account_status,account_group_code,
                dealer_code,customer_id,email) values
                (1,'000123','Fixture TR client','ACTIVE','IEQTY','T123',1,'client@example.invalid'),
                (2,'000124','Fixture EAM client','CLOSED','MARGIN','E001',1,null),
                (3,'000125','Missing dealer','ACTIVE','IEQTY','T404',1,null),
                (4,'000126','Unassigned','ACTIVE','IEQTY',null,1,null),
                (5,'000127','No group','ACTIVE',null,'T123',1,null),
                (6,'000128','Same dealer twice','ACTIVE','IEQTY','T777',1,null),
                (7,'000128','Same dealer twice','ACTIVE','BDQTY','T777',1,null),
                (8,'000129','Two dealers','ACTIVE','IEQTY','T123',1,null),
                (9,'000129','Two dealers','ACTIVE','IEQTY','E001',1,null);
              """);
        }
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map("MASTERSEARCH_DATABASE_URL", fixture)));
        Database db = new Database(new Env(environment));
        try {
          var directory = new PifDirectoryRepository(db);
          assertEquals(Json.map("dealers", List.of(
                  Json.map("code", "E001", "kind", "EAM", "active", true),
                  Json.map("code", "T123", "kind", "TR", "active", true),
                  Json.map("code", "T900", "kind", "TR", "active", false))),
              directory.dealers("shared.desk@EXAMPLE.invalid"));
          assertEquals(Json.map("dealers", List.of(Json.map("code", "T555", "kind", "TR", "active", false))),
              directory.dealers("nullstatus@example.invalid"));
          for (String email : List.of("desk@example.invalid", "shared.desk@example.invalid.other", "%@example.invalid",
              "shared.desk@example.invalid'or'1'='1"))
            assertEquals(Json.map("dealers", List.of()), directory.dealers(email), email);

          assertEquals(Json.map("dealers", List.of(
              Json.map("code", "E001", "kind", "EAM", "active", true),
              Json.map("code", "T123", "kind", "TR", "active", true),
              Json.map("code", "T900", "kind", "TR", "active", false))), directory.dealersByTrUserId(" 000007 "));
          assertEquals(Json.map("dealers", List.of(Json.map("code", "T990", "kind", "TR", "active", true))),
              directory.dealersByTrUserId("7"));
          assertEquals(Json.map("dealers", List.of(Json.map("code", "T555", "kind", "TR", "active", false))),
              directory.dealersByTrUserId("000009"));
          assertEquals(65, Json.objects(directory.dealersByTrUserId("000010").get("dealers")).size(),
              "A TR user ID can own more than fifty dealer codes");
          for (String id : List.of("000008", "0000007", "000099"))
            assertEquals(Json.map("dealers", List.of()), directory.dealersByTrUserId(id), id);

          var corporateAliases = Json.map("dealers", List.of(
              Json.map("code", "E501", "kind", "EAM", "active", true),
              Json.map("code", "T501", "kind", "TR", "active", true),
              Json.map("code", "T502", "kind", "TR", "active", false)));
          assertEquals(corporateAliases, directory.dealers("FIXTURE.ALIAS.ONE@UOBKH.COM"));
          assertEquals(corporateAliases, directory.dealers("fixture.alias.one@UOBKAYHIAN.COM"));
          assertEquals(Json.map("dealers", List.of(Json.map("code", "T503", "kind", "TR", "active", true))),
              directory.dealers("fixture.alias.other@uobkayhian.com"));
          for (var external : Map.of("example.invalid", "T504", "sub.uobkh.com", "T505",
              "uobkh.com.evil.invalid", "T506").entrySet())
            assertEquals(Json.map("dealers", List.of(Json.map("code", external.getValue(), "kind", "TR", "active", true))),
                directory.dealers("fixture.alias.one@" + external.getKey()));
          for (String email : List.of("fixture.alias.missing@uobkh.com", "fixture.alias.one+tag@uobkh.com",
              "fixture.alias.other@example.invalid", "fixture.alias.other@sub.uobkh.com",
              "fixture.alias.other@uobkayhian.com.evil.invalid"))
            assertEquals(Json.map("dealers", List.of()), directory.dealers(email), email);
          for (String email : List.of("fixture.alias.one@uobkh.com@attacker.invalid",
              "fixture.alias.one@uobkayhian.com@", "fixture.alias.one@uobkh.com@",
              "@uobkh.com", "fixture.alias.one@"))
            assertEquals(400, assertThrows(ApiException.class, () -> directory.dealers(email)).status, email);

          assertEquals(Json.map("found", true, "dealerCode", "T123", "kind", "TR"), directory.account("000123"));
          assertEquals(Json.map("found", true, "dealerCode", "E001", "kind", "EAM"), directory.account(" 000124 "));
          assertEquals(Json.map("found", true, "dealerCode", "T777", "kind", "TR"), directory.account("000128"));
          for (String number : List.of("123", "000125", "000126", "000127", "000129", "00012%", "missing"))
            assertEquals(Json.map("found", false), directory.account(number), number);
          assertEquals(9L, ((Number) db.query("mastersearch", "select count(*) as n from gold.dim_account").getFirst().get("n")).longValue());
        } finally { db.close(); }
      } finally { admin.createStatement().execute("drop database \"" + name + "\" with (force)"); }
    }
  }
}
