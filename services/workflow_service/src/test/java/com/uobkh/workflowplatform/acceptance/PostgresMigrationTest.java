package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties="spring.flyway.enabled=true")
@Testcontainers(disabledWithoutDocker = true)
@org.springframework.test.annotation.DirtiesContext
class PostgresMigrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine3.23")
            .withDatabaseName("workflow_test")
            .withUsername("workflow")
            .withPassword("workflow_test");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("flowable.database-schema", () -> "flowable");
        registry.add("flowable.database-schema-update", () -> "true");
    }

    @Autowired
    DataSource dataSource;
    @Autowired
    WorkflowDefinitionService definitions;
    @Autowired
    WorkflowExecutionService executions;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void largeCaseStartIsIdempotentAcrossTopLevelKeyOrderAndRejectsDifferentInput() {
        String key = "caseStartDigest";
        publishCaseWorkflow(key);
        String payload = "x".repeat(1024);
        var variables = new LinkedHashMap<String, Object>();
        variables.put("items", List.of(Map.of("value", payload)));
        variables.put("count", 2);
        var reordered = new LinkedHashMap<String, Object>();
        reordered.put("count", 2);
        reordered.put("items", variables.get("items"));

        var first = executions.start(caseStart(key, "90001", variables));
        assertThat(storedHash("90001")).matches("sha256:[0-9a-f]{64}");
        assertThat(executions.start(caseStart(key, "90001", reordered)).processInstanceId())
                .isEqualTo(first.processInstanceId());

        reordered.put("count", 3);
        assertThatThrownBy(() -> executions.start(caseStart(key, "90001", reordered)))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.getCode()).isEqualTo("CASE_START_REUSED");
                });
    }

    @Test
    void legacyCaseStartCanBeRetriedWithIdenticalInput() {
        String key = "caseStartLegacy";
        publishCaseWorkflow(key);
        var request = caseStart(key, "90002", Map.of("amount", 2));
        var first = executions.start(request);
        jdbc.update("UPDATE application.case_start_identity SET request_hash=? WHERE origin_reference=?",
                key + "|1|FIXTURE-CASE|{amount=2}", "90002");

        assertThat(executions.start(request).processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(storedHash("90002")).matches("sha256:[0-9a-f]{64}");
    }

    @Test
    void unversionedCaseStartRetryStaysPinnedAfterPublishingVersionTwo() {
        String key = "caseStartPinned";
        UUID definitionId = publishCaseWorkflow(key);
        var request = new StartProcessRequest(key, null, "FIXTURE-CASE", Map.of(), ExecutionOrigin.CASE, "90003");
        var first = executions.start(request);
        assertThat(first.workflowVersion()).isEqualTo(1);
        definitions.createDraft(definitionId, "test");
        assertThat(definitions.publish(definitionId, "test").version()).isEqualTo(2);

        var retry = executions.start(request);
        assertThat(retry.processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(retry.workflowVersion()).isEqualTo(1);
    }

    private UUID publishCaseWorkflow(String key) {
        var draft = definitions.create(new CreateWorkflowRequest("Case start fixture", key, WorkflowType.MAIN, null), "test");
        UUID id = draft.definition().id();
        definitions.saveDraft(id,
                new SaveDraftRequest(BpmnFixtures.reusableUserTask(key, "Approval"), draft.draft().lockVersion()));
        definitions.publish(id, "test");
        return id;
    }

    private static StartProcessRequest caseStart(String key, String reference, Map<String, Object> variables) {
        return new StartProcessRequest(key, 1, "FIXTURE-CASE", variables, ExecutionOrigin.CASE, reference);
    }

    private String storedHash(String reference) {
        return jdbc.queryForObject(
                "SELECT request_hash FROM application.case_start_identity WHERE origin_reference=?", String.class, reference);
    }

    @Test
    void createsApplicationAndFlowableSchemas() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getTables(null, "application", "workflow_definition", null).next()).isTrue();
            assertThat(connection.getMetaData().getTables(null, "application", "definition_audit", null).next()).isTrue();
            assertThat(connection.getMetaData().getTables(null, "application", "execution_audit_event", null).next()).isTrue();
            assertThat(connection.getMetaData().getTables(null, "application", "execution_incident", null).next()).isTrue();
            assertThat(connection.getMetaData().getTables(null, "application", "execution_incident_event", null).next()).isTrue();
            assertThat(connection.getMetaData().getTables(null, "flowable", "act_re_procdef", null).next()).isTrue();

            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO application.definition_audit(
                            definition_type, definition_id, definition_key, version_number,
                            action, actor, occurred_at, summary, details)
                        VALUES ('WORKFLOW', '00000000-0000-0000-0000-000000000001',
                            'appendOnlyCheck', 1, 'CREATED', 'test', CURRENT_TIMESTAMP, 'test', '{}')
                        """);
                assertRejected(connection, () -> statement.executeUpdate("""
                        UPDATE application.definition_audit SET summary='changed'
                        WHERE definition_key='appendOnlyCheck'
                        """), "definition_audit is append-only");
                statement.executeUpdate("""
                        INSERT INTO application.execution_audit_event(
                            root_process_instance_id, process_instance_id, workflow_definition_id,
                            workflow_key, workflow_version, event_type, actor, source, occurred_at, summary, details)
                        VALUES ('p1', 'p1', '00000000-0000-0000-0000-000000000001',
                            'appendOnlyCheck', 1, 'PROCESS_STARTED', 'test', 'TEST', CURRENT_TIMESTAMP, 'test', '{}')
                        """);
                assertRejected(connection, () -> statement.executeUpdate("""
                        DELETE FROM application.execution_audit_event WHERE process_instance_id='p1'
                        """), "execution_audit_event is append-only");
                statement.executeUpdate("""
                        INSERT INTO application.execution_incident(
                            id, fingerprint, category, severity, error_code, safe_message, status,
                            attempt_count, first_occurred_at, last_occurred_at)
                        VALUES ('00000000-0000-0000-0000-000000000002', repeat('a', 64),
                            'TEST', 'ERROR', 'TEST_FAILURE', 'safe', 'OPEN', 1,
                            CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """);
                statement.executeUpdate("""
                        INSERT INTO application.execution_incident_event(
                            incident_id, source_event_key, action, attempt, actor, occurred_at, summary, details)
                        VALUES ('00000000-0000-0000-0000-000000000002', 'append-only-event',
                            'OPENED', 1, 'test', CURRENT_TIMESTAMP, 'test', '{}')
                        """);
                assertRejected(connection, () -> statement.executeUpdate("""
                        UPDATE application.execution_incident_event SET summary='changed'
                        WHERE source_event_key='append-only-event'
                        """), "execution_incident_event is append-only");
            } finally {
                connection.rollback();
            }
        }
    }

    /**
     * Postgres aborts the whole transaction on any error, so each expected rejection runs inside a savepoint and is
     * rolled back to it, leaving the transaction usable for the next statement.
     */
    private static void assertRejected(Connection connection, ThrowingCallable mutation, String message)
            throws SQLException {
        Savepoint savepoint = connection.setSavepoint();
        assertThatThrownBy(mutation).hasMessageContaining(message);
        connection.rollback(savepoint);
    }
}
