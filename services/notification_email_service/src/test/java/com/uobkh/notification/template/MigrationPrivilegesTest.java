package com.uobkh.notification.template;

import com.uobkh.notification.tools.MigrateApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class MigrationPrivilegesTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");
    private static final String PASSWORD = UUID.randomUUID().toString();

    @BeforeAll
    static void createDatabaseOwners() {
        var admin = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        admin.execute("CREATE ROLE workbench LOGIN PASSWORD '" + PASSWORD + "'");
        admin.execute("CREATE ROLE notification LOGIN PASSWORD '" + PASSWORD + "'");
        admin.execute("CREATE DATABASE owner_migration OWNER workbench");
        admin.execute("CREATE DATABASE self_migration OWNER notification");
        // An environment's roles carry its prefix; the migrator and the service are separate logins.
        admin.execute("CREATE ROLE uat_notification_email_migrator LOGIN PASSWORD '" + PASSWORD + "'");
        admin.execute("CREATE ROLE uat_notification LOGIN PASSWORD '" + PASSWORD + "'");
        admin.execute("CREATE DATABASE prefixed_migration OWNER uat_notification_email_migrator");
        admin.execute("CREATE DATABASE missing_runtime OWNER workbench");
    }

    @Test
    void ownerMigrationGrantsAppDmlAndSequencesWithoutDdl() {
        var flyway = migrations("owner_migration", "workbench");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(10);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertAppCanWrite("owner_migration");
        var app = appJdbc("owner_migration");
        assertThatThrownBy(() -> app.execute("CREATE TABLE notification.forbidden(id integer)"))
                .isInstanceOf(BadSqlGrammarException.class).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void migrationGrantsTheEnvironmentsRuntimeRole() {
        var flyway = MigrateApplication.flyway(url("prefixed_migration"), "uat_notification_email_migrator", PASSWORD, "uat_notification");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(10);
        assertAppCanWrite("prefixed_migration", "uat_notification");
        assertThatThrownBy(() -> appJdbc("prefixed_migration", "uat_notification").execute("CREATE TABLE notification.forbidden(id integer)"))
                .isInstanceOf(BadSqlGrammarException.class).rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void aMissingRuntimeRoleFailsTheMigrationInsteadOfSkippingGrants() {
        var flyway = MigrateApplication.flyway(url("missing_runtime"), "workbench", PASSWORD, "uat_absent_notification");
        assertThatThrownBy(flyway::migrate).hasStackTraceContaining("uat_absent_notification");
    }

    @Test
    void aRuntimeRoleMustBeAPlainIdentifier() {
        assertThatThrownBy(() -> MigrateApplication.flyway(url("missing_runtime"), "workbench", PASSWORD, "x'; drop"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void appRoleCanStillMigrateItsOwnLocalDatabase() {
        assertThat(migrations("self_migration", "notification").migrate().migrationsExecuted).isEqualTo(10);
        assertAppCanWrite("self_migration");
    }

    private static Flyway migrations(String database, String user) {
        return MigrateApplication.flyway(url(database), user, PASSWORD, "notification");
    }

    private static String url(String database) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
    }

    private static JdbcTemplate appJdbc(String database) {
        return appJdbc(database, "notification");
    }

    private static JdbcTemplate appJdbc(String database, String role) {
        return new JdbcTemplate(new DriverManagerDataSource(url(database), role, PASSWORD));
    }

    private static void assertAppCanWrite(String database) {
        assertAppCanWrite(database, "notification");
    }

    private static void assertAppCanWrite(String database, String role) {
        var app = appJdbc(database, role);
        app.update("INSERT INTO notification.recipient_group VALUES ('migration-test','before','test',now(),'test',now())");
        assertThat(app.queryForObject("SELECT description FROM notification.recipient_group WHERE group_key='migration-test'", String.class))
                .isEqualTo("before");
        assertThat(app.update("UPDATE notification.recipient_group SET description='after' WHERE group_key='migration-test'"))
                .isEqualTo(1);
        assertThat(app.update("DELETE FROM notification.recipient_group WHERE group_key='migration-test'")).isEqualTo(1);
        assertThat(app.queryForObject("SELECT nextval('notification.notification_template_draft_revision_seq')", Long.class))
                .isPositive();
    }
}
