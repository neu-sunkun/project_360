package com.uobkh.caseapi.tools;

import com.uobkh.caseapi.IamDatabase;
import org.flywaydb.core.Flyway;
/** Separate migration gate: starts no server, consumer or scheduler. */
public final class MigrateApplication {
    private MigrateApplication() {}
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
            config.defaultSchema("case_application").schemas("case_application")
                    .locations("classpath:db/migration").load().migrate();
        }
    }
}
