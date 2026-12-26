package com.uobkh.workflowplatform;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class IamDatabaseTest {
    @Test void configuresNewConnectionsWithoutPasswords() {
        var env = new MockEnvironment().withProperty("DATABASE_ROLE_PREFIX", "uat_")
                .withProperty("AWS_REGION", "ap-southeast-1")
                .withProperty("DB_USERNAME", "uat_workflow_role")
                .withProperty("DB_URL", "jdbc:aws-wrapper:postgresql://db.invalid:5432/workflow?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem");
        var database = new IamDatabase();
        try (var pool = database.dataSource(env)) {
            assertEquals("software.amazon.jdbc.Driver", pool.getDriverClassName());
            assertEquals("iam", pool.getDataSourceProperties().getProperty("wrapperPlugins"));
            assertEquals("ap-southeast-1", pool.getDataSourceProperties().getProperty("iamRegion"));
            assertEquals("uat_workflow_role", pool.getUsername());
            assertNull(pool.getPassword());
            assertNull(pool.getConnectionInitSql());
        }
        env.setProperty("DB_USERNAME", "prod_other_role");
        assertThrows(IllegalStateException.class, () -> database.dataSource(env));
    }
}
