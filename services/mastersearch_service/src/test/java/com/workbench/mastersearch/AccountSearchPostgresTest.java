package com.workbench.mastersearch;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.mastersearch.SearchRepository;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Synthetic fixtures in a disposable database only; never writes to the real gold database. */
@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class AccountSearchPostgresTest {
  @Test
  void accountScopeTotalsCsvAndOwnerIsolatedPresetsAndHistoryRemainCompatible() throws Exception {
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
              create schema gold;
              create table gold.dim_customer(customer_id integer, name text, id_number text);
              create table gold.dim_dealer(dealer_code text, name text);
              create table gold.dim_account(account_id integer, customer_id integer,
                account_number text, account_name text, id_number text, account_status text,
                account_group_code text, account_type_code text, account_category text, customer_category_code text,
                base_currency text, date_account_open date, dealer_code text);
              insert into gold.dim_customer values (1, 'Fixture Client', 'FIXTURE-ID');
              insert into gold.dim_account(account_id,customer_id,account_number,account_name,
                account_group_code,account_type_code,account_category,account_status) values
                (101,1,'SYN001','Fixture Equity','IEQTY','CASH','INDIVIDUAL','ACTIVE'),
                (102,1,'SYN002','Fixture Corporate','CEQTY','CASH','CORPORATE','CLOSED'),
                (103,1,'SYN003','Fixture BD','BDQTY','CASH','INDIVIDUAL','SUSPENDED'),
                (104,1,'SYN004','Fixture Margin','MARGIN','MARGIN','MARGIN','CLOSED'),
                (105,null,'SYN005','Fixture Other','MARGIN',null,'OTHER',null),
                (106,1,'SYN006','Fixture No Group',null,'CASH','NO-GROUP','ACTIVE');
              """);
        }
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map("MASTERSEARCH_DATABASE_URL",fixture)));
        Database db = new Database(new Env(env));
        try {
          List<Map<String,Object>> rows=List.of(Json.map("accountId","101"),Json.map("accountId","102"),Json.map("accountId","103"),Json.map("accountId","104"),Json.map("accountId","105"));
          // Preserve the original cross-feature scope/count/CSV assertions in the owning service.
          SearchRepository search = new SearchRepository(db);
          Map<String, Object> spec = searchSpec("accountNumber", "PATTERN", "SYN*");
          List<Map<String, Object>> matches = Json.objects(Json.object(search.search(spec)).get("items"));
          assertEquals(rows.stream().map(row -> row.get("accountId")).toList(),
              matches.stream().map(row -> row.get("__accountId")).toList());
          assertEquals(5L, search.count(spec));
          List<Map<String, Object>> exported = new ArrayList<>();
          search.export(spec, exported::add, () -> false);
          assertEquals(List.of("SYN001", "SYN002", "SYN003", "SYN004", "SYN005"),
              exported.stream().map(row -> row.get("accountNumber")).toList());
          for (String group : List.of("IEQTY", "CEQTY", "BDQTY", "MARGIN")) {
            Map<String, Object> byGroup = searchSpec("accountGroupCode", "EXACT", group);
            List<Map<String, Object>> groupRows = Json.objects(Json.object(search.search(byGroup)).get("items"));
            assertFalse(groupRows.isEmpty(), "Every populated account group must be searchable");
            assertTrue(groupRows.stream().allMatch(row -> group.equals(row.get("accountGroupCode"))));
            assertEquals(groupRows.size(), search.count(byGroup));
          }
          Map<String, Object> closed = searchSpec("accountStatus", "EXACT", "CLOSED");
          assertEquals(2L, search.count(closed));
          assertEquals(0L, search.count(searchSpec("accountNumber", "EXACT", "SYN006")));
          Preferences preferences=new Preferences(db);
          var user=new com.workbench.security.User("fixture","first","Fixture User",null,List.of("reviewer"),Map.of(),"");
          var other=new com.workbench.security.User("fixture","second","Other User",null,List.of("reviewer"),Map.of(),"");
          var favourite=Json.object(preferences.save(user,Json.map("name","Fixture preset","definition",spec)));
          assertTrue(Json.array(preferences.favourites(other)).isEmpty());
          assertThrows(ApiException.class,()->preferences.save(user,Json.map("name","fixture PRESET","definition",spec)));
          assertFalse(preferences.delete(other,Json.text(favourite.get("id"))));
          assertTrue(preferences.delete(user,Json.text(favourite.get("id"))));
          preferences.record(user,SearchRepository.definition(spec),50);
          assertEquals(1,Json.array(preferences.history(user)).size());
          assertTrue(Json.array(preferences.history(other)).isEmpty());
          preferences.clear(user);assertTrue(Json.array(preferences.history(user)).isEmpty());
        } finally {
          db.close();
        }
      } finally {
        admin.createStatement().execute("drop database \"" + name + "\" with (force)");
      }
    }
  }

  private static Map<String, Object> searchSpec(String column, String matchType, String value) {
    return Json.map("criteria", List.of(Json.map("column", column, "matchType", matchType, "value", value)),
        "resultColumns", List.of("accountNumber", "accountGroupCode", "accountStatus"),
        "sortColumn", "accountNumber");
  }
}
