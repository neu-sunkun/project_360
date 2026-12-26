package com.uobkh.notification.tools;

import com.uobkh.notification.IamDatabase;

import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;

/** Separate database gate; starts no HTTP server, SMTP dispatcher or RabbitMQ consumer. */
public final class MigrateApplication {
    private static final Pattern ROLE = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    private MigrateApplication() { }

    public static void main(String[] args) {
        String runtimeRole = System.getenv().getOrDefault("NOTIFICATION_RUNTIME_ROLE", "notification");
        if ("iam".equals(System.getenv("DATABASE_AUTH"))) {
            if (!(System.getenv("DATABASE_ROLE_PREFIX") + "notification").equals(runtimeRole))
                throw new IllegalStateException("Unexpected notification role");
            try (var pool = IamDatabase.migrationPool()) {
                flyway(Flyway.configure().dataSource(pool), runtimeRole).migrate();
            }
            return;
        }
        String url = System.getenv("DB_URL"), user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
        if (url == null || user == null || password == null)
            throw new IllegalStateException("Database migration environment is incomplete");
        flyway(url, user, password, runtimeRole).migrate();
    }

    /**
     * The notification schema's migrations. runtimeRole is the service's DML-only role in this environment (with its
     * role prefix, e.g. uat_notification); afterMigrate.sql grants it access, and fails if it does not exist.
     */
    public static Flyway flyway(String url, String user, String password, String runtimeRole) {
        return flyway(Flyway.configure().dataSource(url, user, password), runtimeRole);
    }

    private static Flyway flyway(org.flywaydb.core.api.configuration.FluentConfiguration config, String runtimeRole) {
        if (runtimeRole == null || !ROLE.matcher(runtimeRole).matches())
            throw new IllegalStateException("NOTIFICATION_RUNTIME_ROLE must be a plain role name");
        return config.defaultSchema("notification").schemas("notification")
                .locations("classpath:db/migration").initSql("SET notification.runtime_role = '" + runtimeRole + "'").load();
    }
}
