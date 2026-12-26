package com.workbench.configuration;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.*;

class SingleDatabaseTest {
  @Test void staleGoldCredentialsCannotEnableAnotherDatabasePool() {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
        "MASTERSEARCH_DATABASE_URL", "postgresql://fixture.invalid/mastersearch",
        "GOLD_DATABASE_URL", "postgresql://must-not-connect.invalid/gold",
        "MASTER_SEARCH_STORE_URL", "postgresql://must-not-connect.invalid/workbench")));
    var database = new Database(new Env(environment));
    assertEquals("postgresql://fixture.invalid/mastersearch", database.url("mastersearch"));
    for (String other : new String[]{"gold","workbench","exports","notifications","pdpa","rws"}) {
      assertThrows(ApiException.class, () -> database.url(other));
      assertThrows(ApiException.class, () -> database.pool(other));
    }
    database.close();
  }

  @Test void missingOwnConnectionDoesNotFallBackToGold() {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture",
        Map.of("GOLD_DATABASE_URL", "postgresql://must-not-connect.invalid/gold")));
    var database = new Database(new Env(environment));
    assertThrows(ApiException.class, () -> database.url("mastersearch"));
    database.close();
  }
}
