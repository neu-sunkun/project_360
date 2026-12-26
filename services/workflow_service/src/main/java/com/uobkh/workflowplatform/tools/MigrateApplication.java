package com.uobkh.workflowplatform.tools;

import com.uobkh.workflowplatform.IamDatabase;

import org.flywaydb.core.Flyway;

/** Separate gated migration command. It starts no web server, engine, publisher or scheduler. */
public final class MigrateApplication {
    private MigrateApplication() { }
    public static void main(String[] args) {
        boolean iam = "iam".equals(System.getenv("DATABASE_AUTH"));
        try (var pool = iam ? IamDatabase.migrationPool() : null) {
            var config = Flyway.configure();
            if (iam) config.dataSource(pool);
            else {
                String url = System.getenv("DB_URL"), user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
                if (url == null || user == null || password == null || password.isBlank())
                    throw new IllegalStateException("Database migration environment is incomplete");
                config.dataSource(url, user, password);
            }
            config.defaultSchema("application").schemas("application")
                    .locations("classpath:db/migration","classpath:db/vendor/postgresql").load().migrate();
        }
    }
}
