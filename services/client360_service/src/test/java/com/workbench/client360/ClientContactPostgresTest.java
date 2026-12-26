package com.workbench.client360;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Synthetic fixtures in a disposable database only; never writes to the real gold database. */
@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class ClientContactPostgresTest {
  /** Every column the detail query reads, so the fixture runs the real clientdata-detail_select.sql. */
  static String table(String name, String columns, Map<String, String> types) {
    return "create table ca." + name + "(" + Arrays.stream(columns.split(" "))
        .map(column -> column + " " + types.getOrDefault(column, "text")).collect(Collectors.joining(", ")) + ");";
  }

  @Test
  void contactByExactAccountNumberAgainstGoldShapedFixtures() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name = "wb_contact_it_" + UUID.randomUUID().toString().replace("-", "");
    String[] credentials = uri.getUserInfo().split(":", 2);
    String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/";
    String fixture = "postgresql://" + uri.getRawUserInfo() + "@" + uri.getHost() + ":" + uri.getPort() + "/" + name;
    var types = Map.of("customer_id", "integer", "account_id", "integer", "date_account_open", "date",
        "id_expired_date", "date", "id_expiry_date", "date", "date_of_birth", "date", "is_active", "boolean");
    try (Connection admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1])) {
      admin.createStatement().execute("create database \"" + name + "\"");
      try {
        try (Connection setup = DriverManager.getConnection(jdbc + name, credentials[0], credentials[1])) {
          setup.createStatement().execute("create schema ca;"
              + table("dim_account", "account_id customer_id account_number account_name email id_number account_group_code"
                  + " dealer_code account_category customer_category_code account_status account_type_code act_as_principal base_currency capacity"
                  + " correspondence_address correspondence_country correspondence_method correspondence_postal_code"
                  + " correspondence_state date_account_open fax home_phone id_expired_date id_issuing_country id_type"
                  + " institution_flag margin_indicator master_flag mobile_phone nationality office_phone"
                  + " ownership_category_code position_account_indicator relationship residence_country segregation"
                  + " special_code special_indicator_1 special_indicator_2 title", types)
              + table("dim_customer", "customer_id name email id_number mobile_phone country_of_birth customer_key"
                  + " date_of_birth fax gender home_phone id_expiry_date id_issuing_country id_type marital_status"
                  + " nationality office_phone pr_status residence_country residential_address residential_country"
                  + " residential_postal_code residential_state title", types)
              + table("dim_dealer", "dealer_code name address country ed_name email is_active mobile_phone office_phone"
                  + " oic_code oic_name postal_code state title", types)
              + """
              insert into ca.dim_customer(customer_id, name, email, id_number, mobile_phone) values
                (1, 'Fixture Client', 'client@example.invalid', 'FIXTURE-ID', '1111'),
                (2, null, null, null, null),
                (3, 'Other Client', 'other@example.invalid', null, null);
              insert into ca.dim_dealer(dealer_code, name, email) values ('T123', 'Fixture Dealer', 'dealer@example.invalid');
              insert into ca.dim_account(account_id, customer_id, account_number, account_name, email, id_number,
                account_group_code, dealer_code) values
                (101, 1, '000123', 'Fixture Equity', 'account@example.invalid', 'FIXTURE-ID', 'IEQTY', 'T123'),
                (102, 1, '000123', 'Fixture Equity', null, null, 'MARGIN', 'T123'),
                (103, 2, '000124', 'Fixture Account Name', 'account@example.invalid', null, 'IEQTY', null),
                (104, null, '000125', 'No Customer', null, null, 'IEQTY', null),
                (105, 1, '000126', 'Shared Number', null, null, 'IEQTY', null),
                (106, 3, '000126', 'Shared Number', null, null, 'IEQTY', null),
                (107, 1, '000127', 'No Group', null, null, null, null),
                (108, 1, '123', 'Stripped Zeroes', null, null, 'IEQTY', null),
                (109, null, '000128', 'Same Name', 'one@example.invalid', null, 'IEQTY', null),
                (110, null, '000128', 'Same Name', 'two@example.invalid', null, 'IEQTY', null);
              """);
        }
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map("CENTRALISED_ADDRESS_DATABASE_URL", fixture)));
        Database db = new Database(new Env(env));
        try {
          var clients = new ClientRepository(db);
          // Two eligible accounts of one customer under one number agree, so they are one contact.
          assertEquals(Json.map("found", true, "accountNumber", "000123", "clientName", "Fixture Client",
              "email", "client@example.invalid"), clients.contact("000123"));
          // Customer columns fall back to the account's, exactly as in the account detail view.
          assertEquals(Json.map("found", true, "accountNumber", "000124", "clientName", "Fixture Account Name",
              "email", "account@example.invalid"), clients.contact("000124"));
          assertEquals(Json.map("found", true, "accountNumber", "000125", "clientName", "No Customer", "email", null),
              clients.contact("000125"));
          assertEquals(Json.map("found", false), clients.contact("000126"), "Different customers are ambiguous");
          assertEquals(Json.map("found", false), clients.contact("000128"), "Different emails are ambiguous");
          assertEquals(Json.map("found", false), clients.contact("000127"), "Outside the shared eligibility scope");
          assertEquals(Json.map("found", false), clients.contact("00123"), "Exact match keeps leading zeroes");
          assertEquals(Json.map("found", false), clients.contact("999999"));
          assertEquals("123", clients.contact(" 123 ").get("accountNumber"));
        } finally {
          db.close();
        }
      } finally {
        admin.createStatement().execute("drop database \"" + name + "\" with (force)");
      }
    }
  }
}
