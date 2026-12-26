package com.workbench.mastersearch;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import com.workbench.shared.Resources;
import java.net.URI;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class GoldLocalTablesPostgresTest {
  @Test
  void searchEamExportsAndPreferencesUseOnlyTheOwningDatabase() throws Exception {
    URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String[] credentials = uri.getUserInfo().split(":", 2);
    String suffix = UUID.randomUUID().toString().replace("-", "");
    String databaseName = "wb_search_it_" + suffix;
    String role = "wb_search_reader_" + suffix;
    String password = "fixture_" + suffix;
    int port = uri.getPort() < 0 ? 5432 : uri.getPort();
    String address = uri.getHost() + ":" + port;
    String jdbc = "jdbc:postgresql://" + address + "/";

    try (var admin = DriverManager.getConnection(jdbc + "postgres", credentials[0], credentials[1]);
        var ddl = admin.createStatement()) {
      ddl.execute("create role " + role + " login password '" + password + "'");
      try {
        ddl.execute("create database " + databaseName);
        try {
          ddl.execute("revoke connect on database " + databaseName + " from public");
          ddl.execute("grant connect on database " + databaseName + " to " + role);
          try (var fixture = DriverManager.getConnection(jdbc + databaseName, credentials[0], credentials[1]);
              var setup = fixture.createStatement()) {
            setup.execute(Resources.text("sql/local-gold-fixture.sql"));
            setup.execute("grant usage on schema gold,app_meta to " + role);
            setup.execute("grant select on all tables in schema gold,app_meta to " + role);
            setup.execute("grant usage,create on schema public to " + role);
          }

          var environment = new StandardEnvironment();
          environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
              "MASTERSEARCH_DATABASE_URL",
              "postgresql://" + role + ":" + password + "@" + address + "/" + databaseName)));
          var db = new Database(new Env(environment));
          try {
            verifySearchAndPreferences(db);
            verifyExportAcrossBatches(new SearchRepository(db));
            assertThrows(ApiException.class, () -> db.url("gold"));
            var denied = assertThrows(Database.DatabaseFailure.class, () -> db.update(
                "mastersearch", "update gold.dim_account set account_name=account_name where false"));
            assertEquals("42501", denied.code, "The runtime fixture role can only read Gold");
          } finally {
            db.close();
          }
        } finally {
          ddl.execute("drop database if exists " + databaseName + " with (force)");
        }
      } finally {
        ddl.execute("drop role if exists " + role);
      }
    }
  }

  private static void verifySearchAndPreferences(Database db) {
    var search = new SearchRepository(db);
    var spec = Json.map(
        "criteria", List.of(Json.map("column", "accountNumber", "matchType", "PATTERN", "value", "00012*")),
        "resultColumns", List.of("accountNumber", "accountGroupCode", "accountStatus"),
        "sortColumn", "accountNumber");
    assertEquals(2, Json.array(Json.object(search.search(spec)).get("items")).size());
    assertEquals(2L, search.count(spec));
    assertEquals(List.of("000123", "000124"),
        exportedRows(search, spec).stream().map(row -> row.get("accountNumber")).toList());

    var categorySpec = Json.map(
        "criteria", List.of(Json.map("column", "accountCategory", "matchType", "EXACT", "value", "CORPORATION")),
        "resultColumns", List.of("accountNumber", "accountCategory"),
        "sortColumn", "accountCategory");
    assertEquals(1L, search.count(categorySpec));
    assertEquals(List.of(Json.map("__accountId", "1", "accountNumber", "000123", "accountCategory", "CORPORATION")),
        Json.object(search.search(categorySpec)).get("items"));
    assertEquals(List.of(Json.map("accountNumber", "000123", "accountCategory", "CORPORATION")),
        exportedRows(search, categorySpec));

    var indicators = List.of("specialIndicator1", "specialIndicator2");
    assertTrue(search.columns().containsAll(List.of(
        Json.map("key", "specialIndicator1", "label", "Special indicator 1"),
        Json.map("key", "specialIndicator2", "label", "Special indicator 2"))));
    var indicatorSpec = Json.map(
        "criteria", List.of(
            Json.map("column", "specialIndicator1", "matchType", "EXACT", "value", "alpha"),
            Json.map("column", "specialIndicator2", "matchType", "PATTERN", "value", "FLAG-*")),
        "resultColumns", indicators, "sortColumn", "accountNumber");
    var indicatorResult = Json.object(search.search(indicatorSpec));
    assertEquals(indicators, indicatorResult.get("columns"));
    assertEquals(List.of(Json.map("__accountId", "1", "specialIndicator1", "ALPHA", "specialIndicator2", "FLAG-1")),
        indicatorResult.get("items"));
    assertEquals(1L, search.count(indicatorSpec));
    assertEquals(List.of(Json.map("specialIndicator1", "ALPHA", "specialIndicator2", "FLAG-1")),
        exportedRows(search, indicatorSpec));

    var eam = new EamRepository(db);
    assertEquals(true, Json.object(eam.scan("000123")).get("matched"));
    assertEquals(false, Json.object(eam.scan("000124")).get("matched"));
    assertEquals(true, Json.object(search.sourceStatus()).get("connected"));
    var user = new User("fixture", "owner", "Fixture", null, List.of("reviewer"), Map.of(), "");
    var preferences = new Preferences(db);
    assertNotNull(preferences.save(user, Json.map("name", "Fixture preset", "definition", spec)));
    preferences.record(user, SearchRepository.definition(spec), 2);
    assertEquals(1, Json.array(preferences.favourites(user)).size());
    assertEquals(1, Json.array(preferences.history(user)).size());
  }

  private static void verifyExportAcrossBatches(SearchRepository search) {
    var spec = Json.map(
        "criteria", List.of(Json.map("column", "accountNumber", "matchType", "PATTERN", "value", "BATCH*")),
        "resultColumns", List.of("accountNumber"), "sortColumn", "accountName");
    List<String> expected = IntStream.rangeClosed(1, 4001).mapToObj(id -> "BATCH" + id).toList();
    assertEquals(expected,
        exportedRows(search, spec).stream().map(row -> row.get("accountNumber")).toList());
  }

  private static List<Map<String, Object>> exportedRows(SearchRepository search, Map<String, Object> spec) {
    var rows = new ArrayList<Map<String, Object>>();
    search.export(spec, rows::add, () -> false);
    return rows;
  }
}
