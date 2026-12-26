package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseRolesTest {
  @Test void rolesCarryTheEnvironmentPrefix() {
    assertEquals("workbench_entra_sync", DatabaseRoles.name(Map.of(), "workbench_entra_sync"));
    assertEquals("uat_workbench_entra_sync", DatabaseRoles.name(Map.of("DATABASE_ROLE_PREFIX", "uat_"), "workbench_entra_sync"));
    for (String prefix : new String[] {"uat", "UAT_", "uat_\"; --", "staging_"})
      assertThrows(IllegalStateException.class, () -> DatabaseRoles.name(Map.of("DATABASE_ROLE_PREFIX", prefix), "workbench_entra_sync"), prefix);
  }

  @Test void migrationsGrantToThePrefixedRoleOnly() {
    String sql = "GRANT USAGE ON SCHEMA rbac TO workbench_entra_sync;\n"
        + "GRANT SELECT ON rbac.users TO workbench_entra_sync, workbench_rbac_manager;\n"
        + "SELECT pg_notify('workbench_rbac_changed','v1'); -- workbench_entra_sync_audit stays\n";
    String rendered = DatabaseRoles.render(sql, Map.of("DATABASE_ROLE_PREFIX", "dev_"));
    assertEquals("GRANT USAGE ON SCHEMA rbac TO dev_workbench_entra_sync;\n"
        + "GRANT SELECT ON rbac.users TO dev_workbench_entra_sync, dev_workbench_rbac_manager;\n"
        + "SELECT pg_notify('workbench_rbac_changed','v1'); -- workbench_entra_sync_audit stays\n", rendered);
    assertEquals(sql, DatabaseRoles.render(sql, Map.of()));
  }
}
