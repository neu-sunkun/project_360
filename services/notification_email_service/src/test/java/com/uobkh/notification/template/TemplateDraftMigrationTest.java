package com.uobkh.notification.template;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class TemplateDraftMigrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    @Test
    void upgradesAPopulatedV5SchemaWithoutRewritingPublishedVersions() {
        var configuration = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("notification").schemas("notification").locations("classpath:db/migration");
        configuration.target("5").load().migrate();
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        source.setSchema("notification");
        var jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO notification.notification_template(template_key,version,subject_template,text_template,created_by,created_at) VALUES('test.existing',7,'Original','Original body','test','2026-01-01T00:00:00Z')");
        var before = jdbc.queryForMap("SELECT * FROM notification.notification_template WHERE template_key='test.existing'");
        var flyway = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("notification").schemas("notification").locations("classpath:db/migration").load();
        // V6 retains SES tracking, V7/V8 add drafts, V9 guards published versions, and V10 seeds the PIF request.
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(5);
        assertThat(jdbc.queryForMap("SELECT * FROM notification.notification_template WHERE template_key='test.existing'")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_template_draft", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_delivery_event", Integer.class)).isZero();
        var template = new TemplateRepository(JdbcClient.create(source)).find("pif.eam-approval-request", 1).orElseThrow();
        var renderer = new TemplateRenderer();
        for (String approver : List.of("EAM", "client")) {
            var rendered = renderer.render(template, Map.of("orderReference", "PIF-123", "approver", approver));
            assertThat(rendered.subject()).isEqualTo("Approval requested for PIF order PIF-123");
            assertThat(rendered.textBody())
                    .contains("PIF-123 is awaiting approval", "addressed to the " + approver)
                    .contains("Either the EAM or the client can approve", "no further action is needed");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification", Integer.class)).isZero();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
}
