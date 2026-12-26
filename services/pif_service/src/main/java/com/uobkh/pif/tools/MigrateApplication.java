package com.uobkh.pif.tools;

import com.uobkh.pif.IamDatabase;

/** Explicit migration mode: no web server, scheduled jobs, consumers or other application beans. */
public final class MigrateApplication {
    private MigrateApplication() { }
    public static void run() {
        boolean iam = "iam".equals(System.getenv("DATABASE_AUTH"));
        try (var pool = iam ? IamDatabase.migrationPool() : null) {
            var config = org.flywaydb.core.Flyway.configure();
            if (iam) config.dataSource(pool);
            else {
                String url = System.getenv("DB_URL"), user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
                if (url == null || user == null || password == null || password.isBlank())
                    throw new IllegalStateException("Database migration environment is incomplete");
                config.dataSource(url, user, password);
            }
            config.schemas("pif").defaultSchema("pif")
                    .locations("classpath:db/migration").load().migrate();
        }
    }
}
