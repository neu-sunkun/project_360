package com.workbench.shared;

import static org.junit.jupiter.api.Assertions.*;
import com.zaxxer.hikari.HikariConfig;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class IamDatabaseTest {
  @Test void signsOnlyForTheDeployedIdentity() {
    var env = new MockEnvironment().withProperty("DATABASE_ROLE_PREFIX", "uat_")
        .withProperty("AWS_REGION", "ap-southeast-1");
    var pool = new HikariConfig();
    var uri = URI.create("postgresql://uat_mastersearch_role@db.invalid:5432/mastersearch?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem&currentSchema=mastersearch");
    pool.setJdbcUrl("jdbc:postgresql://db.invalid:5432/mastersearch");
    pool.setUsername(uri.getUserInfo());
    IamDatabase.configure(pool, new Env(env), uri);
    assertNull(pool.getDriverClassName());
    env.setProperty("DATABASE_AUTH", "iam");
    IamDatabase.configure(pool, new Env(env), uri);
    assertTrue(pool.getJdbcUrl().startsWith("jdbc:aws-wrapper:postgresql:"));
    assertEquals("software.amazon.jdbc.Driver", pool.getDriverClassName());
    assertEquals("iam", pool.getDataSourceProperties().getProperty("wrapperPlugins"));
    assertNull(pool.getPassword());
    assertNull(pool.getConnectionInitSql());
    env.setProperty("DATABASE_ROLE_PREFIX", "prod_");
    assertThrows(IllegalStateException.class, () -> IamDatabase.configure(pool, new Env(env), uri));
  }
}
