package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class IamDatabaseTest {
    @Test void configuresNewConnectionsWithoutPasswords() {
        var env = new MockEnvironment().withProperty("DATABASE_ROLE_PREFIX", "uat_")
                .withProperty("AWS_REGION", "ap-southeast-1")
                .withProperty("INBOX_DB_USERNAME", "uat_notification_inbox_role")
                .withProperty("DATABASE_SESSION_ROLE", "uat_workbench_inbox_service")
                .withProperty("INBOX_DB_URL", "jdbc:aws-wrapper:postgresql://db.invalid:5432/notification_inbox?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem&currentSchema=notification_inbox");
        var database = new IamDatabase();
        try (var pool = database.dataSource(env)) {
            assertEquals("software.amazon.jdbc.Driver", pool.getDriverClassName());
            assertEquals("iam", pool.getDataSourceProperties().getProperty("wrapperPlugins"));
            assertEquals("ap-southeast-1", pool.getDataSourceProperties().getProperty("iamRegion"));
            assertEquals("uat_notification_inbox_role", pool.getUsername());
            assertNull(pool.getPassword());
            assertEquals("SET ROLE \"uat_workbench_inbox_service\"", pool.getConnectionInitSql());
        }
        env.setProperty("DATABASE_SESSION_ROLE", "prod_other_role");
        assertThrows(IllegalStateException.class, () -> database.dataSource(env));
    }
}
