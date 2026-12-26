package com.uobkh.notification;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class IamDatabaseTest {
    @Test void configuresNewConnectionsWithoutPasswords() {
        var env = new MockEnvironment().withProperty("DATABASE_ROLE_PREFIX", "uat_")
                .withProperty("AWS_REGION", "ap-southeast-1")
                .withProperty("DB_USERNAME", "uat_notification_email_role")
                .withProperty("DATABASE_SESSION_ROLE", "uat_notification")
                .withProperty("DB_URL", "jdbc:aws-wrapper:postgresql://db.invalid:5432/notification_email?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem");
        var database = new IamDatabase();
        try (var pool = database.dataSource(env)) {
            assertEquals("software.amazon.jdbc.Driver", pool.getDriverClassName());
            assertEquals("iam", pool.getDataSourceProperties().getProperty("wrapperPlugins"));
            assertEquals("ap-southeast-1", pool.getDataSourceProperties().getProperty("iamRegion"));
            assertEquals("uat_notification_email_role", pool.getUsername());
            assertNull(pool.getPassword());
            assertEquals("SET ROLE \"uat_notification\"", pool.getConnectionInitSql());
        }
        env.setProperty("DATABASE_SESSION_ROLE", "prod_other_role");
        assertThrows(IllegalStateException.class, () -> database.dataSource(env));
    }
}
