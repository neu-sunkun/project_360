package com.workbench;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.shared.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class RwsDatabaseIdentityTest {
  @Test void secretMustMatchTheDeployment() {
    var env = new MockEnvironment().withProperty("RWS_DB_USERNAME", "uat_workbench_rws_writer");
    var database = new Database(new Env(env));
    String valid = "postgresql://uat_workbench_rws_writer:fixture@db.invalid/inhousesystems?sslmode=verify-full";
    env.setProperty("RWS_DATABASE_URL", valid);
    assertEquals(valid, database.url("rws"));
    for (String bad : new String[] {valid.replace("uat_", "prod_"), valid.replace("inhousesystems", "rws"),
        valid + "&user=other", "invalid url", ""}) {
      env.setProperty("RWS_DATABASE_URL", bad);
      assertThrows(ApiException.class, () -> database.url("rws"));
    }
  }
}
