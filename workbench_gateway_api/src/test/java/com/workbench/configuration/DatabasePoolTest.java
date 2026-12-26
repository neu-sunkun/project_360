package com.workbench.configuration;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

class DatabasePoolTest {
  static Database database(String... settings) {
    var environment=new MockEnvironment().withProperty("MASTER_SEARCH_STORE_URL","postgresql://fixture:fixture@localhost:5432/workbench");
    for (int i=0;i<settings.length;i+=2) environment.setProperty(settings[i],settings[i+1]);
    return new Database(new Env(environment));
  }

  @Test void everyPoolHasStatementAndSocketTimeouts() {
    var db=database();
    for (String name:List.of("workbench","exports","notifications","centralised_address")) {
      var config=db.config(name);
      assertTrue(config.getConnectionInitSql().contains("SET statement_timeout = 15000"),name);
      // Outlasts both the 15s default and the 30s SET LOCAL in write transactions.
      assertEquals("35",config.getDataSourceProperties().get("socketTimeout"),name);
    }
    assertTrue(database("ENTRA_ACCESS_DATABASE_URL","postgresql://fixture@localhost/entra_access").config("entra_access")
      .getConnectionInitSql().startsWith("SET timezone TO 'Asia/Singapore'; SET statement_timeout = 15000"));
    var longer=database("DATABASE_STATEMENT_TIMEOUT_MS","60000").config("workbench");
    assertTrue(longer.getConnectionInitSql().endsWith("SET statement_timeout = 60000"));
    assertEquals("65",longer.getDataSourceProperties().get("socketTimeout"));
  }

  @Test void poolSizeIsPerDatabaseWithTheSharedSettingAsFallback() {
    assertEquals(5,database().config("workbench").getMaximumPoolSize());
    var db=database("CLIENT_DATA_MAX_POOL_SIZE","7","NOTIFICATIONS_DATABASE_MAX_POOL_SIZE","3","CENTRALISED_ADDRESS_DATABASE_MAX_POOL_SIZE","2");
    assertEquals(7,db.config("workbench").getMaximumPoolSize());
    assertEquals(3,db.config("notifications").getMaximumPoolSize());
    assertEquals(2,db.config("centralised_address").getMaximumPoolSize());
  }

  @Test void domainDatabasesAreRejectedEvenWithLegacyCredentials() {
    var db=database("PDPA_DATABASE_URL","postgresql://fixture@localhost/inhousesystems",
      "RWS_DATABASE_URL","postgresql://fixture@localhost/inhousesystems");
    assertThrows(ApiException.class,()->db.url("pdpa"));
    assertThrows(ApiException.class,()->db.url("rws"));
    var remote=database("INBOX_SERVICE_URL","http://inbox:8083");
    for(String name:List.of("workbench","notifications","exports","mastersearch","sharedservices"))
      assertThrows(ApiException.class,()->remote.url(name));
  }

  /** Read-only check that plain queries, snapshots and write transactions get the intended timeouts. */
  @EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
  @Test void timeoutsApplyToQueriesSnapshotsAndWrites() {
    var db=database("MASTER_SEARCH_STORE_URL",System.getenv("JAVA_TEST_DATABASE_URL"));
    try {
      assertEquals("15s",db.query("workbench","SHOW statement_timeout").getFirst().get("statement_timeout"));
      assertEquals("15s",db.transaction("workbench",true,s->s.query("SHOW statement_timeout").getFirst().get("statement_timeout")));
      assertEquals("30s",db.transaction("workbench",false,s->s.query("SHOW statement_timeout").getFirst().get("statement_timeout")));
      assertEquals("15s",db.query("workbench","SHOW statement_timeout").getFirst().get("statement_timeout"));
    } finally { db.close(); }
  }
}
