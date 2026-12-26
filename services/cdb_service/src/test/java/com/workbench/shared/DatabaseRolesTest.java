package com.workbench.shared;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DatabaseRolesTest {
  private static Env env(String prefix) {
    var environment = new MockEnvironment();
    if (prefix != null) environment.setProperty("DATABASE_ROLE_PREFIX", prefix);
    return new Env(environment);
  }

  @Test
  void readerAndWriterUseTheirOwnLogins() {
    for (String prefix : new String[] {"", "dev_", "uat_", "prod_"}) {
      for (String login : new String[] {"cdb_service_reader", "cdb_service_writer"}) {
        var uri = java.net.URI.create("postgresql://" + prefix + login + ":fixture@db.invalid/cdb");
        assertEquals(prefix + login, DatabaseRoles.login(env(prefix), uri, login, false));
      }
    }
  }

  @Test
  void onlyAnEnvironmentPrefixIsAccepted() {
    for (String prefix : new String[] {"dev", "UAT_", "staging_"})
      assertThrows(IllegalStateException.class, () -> DatabaseRoles.name(env(prefix), "cdb_service_reader"));
  }

  @Test
  void rejectsWrongPoolEnvironmentAndRoleOverrides() {
    var uri = java.net.URI.create("postgresql://uat_cdb_service_writer:fixture@db.invalid/cdb");
    assertThrows(IllegalArgumentException.class, () -> DatabaseRoles.login(env("uat_"), uri, "cdb_service_reader", false));
    assertThrows(IllegalArgumentException.class, () -> DatabaseRoles.login(env("prod_"), uri, "cdb_service_writer", false));
    assertThrows(IllegalArgumentException.class, () -> DatabaseRoles.login(env("uat_"),
        java.net.URI.create(uri + "?options=role%3Dother"), "cdb_service_writer", false));
  }
}
