package com.workbench.shared;

import static org.junit.jupiter.api.Assertions.*;
import com.zaxxer.hikari.HikariConfig;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class IamDatabaseTest {
  @Test void signsOnlyForTheDeployedIdentity() {
    var env = new MockEnvironment().withProperty("DATABASE_ROLE_PREFIX", "uat_")
        .withProperty("READER_DATABASE_SESSION_ROLE", "uat_cdb_service_reader")
        .withProperty("AWS_REGION", "ap-southeast-1");
    var pool = new HikariConfig();
    var uri = URI.create("postgresql://uat_cdb_role@db.invalid:5432/cdb?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem");
    pool.setJdbcUrl("jdbc:postgresql://db.invalid:5432/cdb");
    pool.setUsername(uri.getUserInfo());
    IamDatabase.configure(pool, new Env(env), uri, "reader");
    assertNull(pool.getDriverClassName());
    env.setProperty("DATABASE_AUTH", "iam");
    IamDatabase.configure(pool, new Env(env), uri, "reader");
    assertTrue(pool.getJdbcUrl().startsWith("jdbc:aws-wrapper:postgresql:"));
    assertEquals("software.amazon.jdbc.Driver", pool.getDriverClassName());
    assertEquals("iam", pool.getDataSourceProperties().getProperty("wrapperPlugins"));
    assertNull(pool.getPassword());
    assertEquals("SET ROLE \"uat_cdb_service_reader\"", pool.getConnectionInitSql());
    env.setProperty("DATABASE_ROLE_PREFIX", "prod_");
    assertThrows(IllegalStateException.class, () -> IamDatabase.configure(pool, new Env(env), uri, "reader"));
  }
}
