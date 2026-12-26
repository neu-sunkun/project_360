package com.workbench.mastersearch;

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
class EamPostgresTest {
  @Test
  void assignedEDealerJoinAndSharedScopeAreEnforcedForExactAccountNumbers() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name = "wb_eam_it_" + UUID.randomUUID().toString().replace("-", "");
    String[] credentials = uri.getUserInfo().split(":", 2);
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String fixture = "postgresql://" + uri.getRawUserInfo() + "@" + uri.getHost() + ":" + uri.getPort() + "/" + name;
    try (Connection admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("create database \"" + name + "\"");
      try {
        try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
          setup.createStatement().execute("""
              create schema gold;
              create table gold.dim_customer(customer_id integer,name text,id_number text,email text,mobile_phone text);
              create table gold.dim_dealer(dealer_code text,name text,title text,is_active boolean,email text,
                office_phone text,mobile_phone text,address text,postal_code text,state text,country text,
                oic_name text,oic_code text,ed_name text);
              create table gold.dim_account(account_id bigint,account_number text,account_name text,account_status text,
                account_group_code text,account_type_code text,account_category text, customer_category_code text,base_currency text,
                date_account_open date,dealer_code text,customer_id integer,id_number text,email text,mobile_phone text,
                margin_indicator text,position_account_indicator boolean,master_flag boolean,act_as_principal boolean,
                institution_flag boolean,special_code text,correspondence_address text);
              insert into gold.dim_customer values (1,'Fixture Client','TEST-ID','client@example.invalid','1111');
              insert into gold.dim_dealer(dealer_code,name,is_active,email) values
                ('E001','Fixture EAM',true,'dealer@example.invalid'),('E002','Inactive EAM',false,null),
                ('A001','Non EAM',true,null),('AE001','Not an E prefix',true,null);
              insert into gold.dim_account(account_id,account_number,account_name,account_status,account_group_code,
                dealer_code,customer_id) values
                (1,'000123','Fixture Margin','CLOSED','MARGIN','E001',1),
                (2,'000124','Non EAM','ACTIVE','IEQTY','A001',1),
                (3,'000125','Missing dealer','ACTIVE','IEQTY','E404',1),
                (4,'000126','Unassigned','ACTIVE','IEQTY',null,1),
                (5,'000127','No customer','SUSPENDED','BDQTY','E002',null),
                (6,'000128','No group','ACTIVE',null,'E001',1),
                (7,'000129','E not at start','ACTIVE','IEQTY','AE001',1),
                (8,'000123','Second account','ACTIVE','BDQTY','E002',1);
              update gold.dim_account set account_category='INDIVIDUAL', customer_category_code='NOMINEES' where account_id=1;
              """);
        }
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map("MASTERSEARCH_DATABASE_URL", fixture)));
        Database db = new Database(new Env(environment));
        try {
          EamRepository eam = new EamRepository(db);
          var matched = Json.object(eam.scan("000123"));
          assertEquals(true, matched.get("matched"));
          var items = Json.objects(matched.get("items"));
          assertEquals(2, items.size(), "Duplicate numbers must not silently select an arbitrary account");
          var account = Json.object(items.getFirst().get("account"));
          var dealer = Json.object(items.getFirst().get("dealer"));
          assertEquals("000123", account.get("accountNumber"));
          assertEquals("CLOSED", account.get("accountStatus"));
          assertEquals("CORPORATION", account.get("accountCategory"));
          assertEquals("Fixture Client", account.get("clientName"));
          assertEquals("E001", dealer.get("code"));
          assertEquals("dealer@example.invalid", dealer.get("email"));
          for (String number : List.of("123", "000124", "000125", "000126", "000128", "000129", "missing", "00012*", "000123' OR '1'='1")) {
            var result = Json.object(eam.scan(number));
            assertEquals(false, result.get("matched"));
            assertEquals(List.of(), result.get("items"));
            assertEquals(EamRepository.NO_MATCH, result.get("message"));
          }
          var orphan = Json.objects(Json.object(eam.scan("000127")).get("items")).getFirst();
          assertEquals("No customer", Json.object(orphan.get("account")).get("clientName"));
          assertEquals(false, Json.object(orphan.get("dealer")).get("isActive"));
          assertEquals(8L, ((Number) db.query("mastersearch", "select count(*) as n from gold.dim_account").getFirst().get("n")).longValue());
        } finally { db.close(); }
      } finally { admin.createStatement().execute("drop database \"" + name + "\" with (force)"); }
    }
  }
}
