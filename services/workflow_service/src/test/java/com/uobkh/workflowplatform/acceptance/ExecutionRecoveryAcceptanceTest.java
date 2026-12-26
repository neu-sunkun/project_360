package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.access.WorkflowCaseAccessFilter;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.*;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties="spring.datasource.url=jdbc:h2:mem:executionRecovery;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ExecutionRecoveryAcceptanceTest {
    @Autowired DeadLetterJobQuery deadLetters;
    static final String GATEWAY_KEY = "test-only-gateway-credential-0123456789";
    static final String CASE_KEY = "test-only-case-api-credential-0123456789";
    static Path keyFile(String value) {
        try { Path path = Files.createTempFile("recovery-test-", ".key"); Files.writeString(path, value); path.toFile().deleteOnExit(); return path; }
        catch (java.io.IOException error) { throw new IllegalStateException(error); }
    }
    static final Path gatewayFile = keyFile(GATEWAY_KEY), caseFile = keyFile(CASE_KEY);
    @DynamicPropertySource static void credentials(DynamicPropertyRegistry registry) {
        registry.add("execution-recovery.gateway-key-file", gatewayFile::toString);
        registry.add("execution-recovery.case-key-file", caseFile::toString);
    }
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired ExecutionRecoveryService recovery;
    @Autowired ExecutionIncidentService incidents;
    @Autowired RuntimeService runtime;
    @Autowired HistoryService history;
    @Autowired ManagementService management;
    @Autowired TaskService tasks;
    @Autowired JdbcTemplate jdbc;
    @Autowired WorkflowExecutionController controller;
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;

    UUID publish(String key, boolean async) {
        var definition = definitions.create(new CreateWorkflowRequest(key, key, WorkflowType.MAIN, null), "test");
        String xml = BpmnFixtures.reusableUserTask(key, "Review")
                .replace("<bpmn:userTask ", "<bpmn:userTask app:assignee=\"${requiredApprover}\" " + (async ? "flowable:async=\"true\" " : ""));
        definitions.saveDraft(definition.definition().id(), new SaveDraftRequest(xml, definition.draft().lockVersion()), "test");
        definitions.publish(definition.definition().id(), "test");
        return definition.definition().id();
    }
    ExecutionSummaryResponse failStart(String key, ExecutionOrigin origin, String reference, String business) {
        assertThatThrownBy(() -> executions.start(new StartProcessRequest(key, 1, business, Map.of(), origin, reference)))
                .isInstanceOf(RuntimeException.class);
        return executions.list(key, business, "FAILED", origin, null, null, false, 0, 25).items().stream()
                .filter(item -> java.util.Objects.equals(reference, item.originReference()))
                .findFirst().orElseThrow();
    }
    RestartExecutionRequest inputs() { return new RestartExecutionRequest(Map.of("requiredApprover", "alice"), null, null, null, false); }

    @Test void listsRolledBackStartsAndRecoversPinnedVersionExactlyOnce() {
        UUID definition = publish("recoverStart", false);
        var failed = failStart("recoverStart", ExecutionOrigin.TEST, "test-recovery", "TEST-RECOVERY");
        assertThat(failed.processInstanceId()).isNull();
        assertThat(failed.recoveryAction()).isEqualTo("START");
        assertThat(history.createHistoricProcessInstanceQuery().processDefinitionKey("recoverStart").count()).isZero();
        definitions.createDraft(definition, "test"); definitions.publish(definition, "test");
        UUID id = UUID.fromString(failed.failureId());
        var process = recovery.restart(id, inputs(), "supervisor", "trace", GATEWAY_KEY, "sup", false);
        assertThat(process.workflowVersion()).isEqualTo(1);
        assertThat(process.origin()).isEqualTo("TEST");
        assertThat(tasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult().getAssignee()).isEqualTo("alice");
        assertThat(recovery.restart(id, inputs(), "supervisor", "trace-repeat", GATEWAY_KEY, "sup", false).processInstanceId()).isEqualTo(process.processInstanceId());
        assertThat(history.createHistoricProcessInstanceQuery().processDefinitionKey("recoverStart").count()).isEqualTo(1);
        assertThat(incidents.detail(id).incident().status()).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForList("SELECT details FROM application.execution_incident_event WHERE incident_id=?", id).toString()).doesNotContain("requiredApprover", "alice");
        assertThat(executions.list("recoverStart", null, "FAILED", null, null, null, false, 0, 25).totalElements()).isZero();
    }

    @Test void scopesReferenceLessStartsByIncidentAndFollowsOnlyTheirRecoveredExecution() throws Exception {
        publish("incidentScopedStart", false);
        var selected = failStart("incidentScopedStart", ExecutionOrigin.TEST, "attempt-one", null);
        var other = failStart("incidentScopedStart", ExecutionOrigin.TEST, "attempt-two", null);
        UUID id = UUID.fromString(selected.failureId());
        assertThat(other.failureId()).isNotEqualTo(selected.failureId());
        var unrelated = executions.start(new StartProcessRequest("incidentScopedStart", 1, null,
                Map.of("requiredApprover", "alice"), ExecutionOrigin.TEST, "successful-other"));
        var page = executions.list(null, null, null, null, null, null, false, id, 0, 25);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.failureId()).isEqualTo(selected.failureId());
            assertThat(item.processInstanceId()).isNull();
            assertThat(item.businessKey()).isNull();
        });
        assertThat(executions.list(null, null, null, null, null, null, false, id, 1, 1).items()).isEmpty();
        assertThat(executions.list(null, "different-reference", null, null, null, null, false, id, 0, 25).totalElements()).isZero();
        var rbac = org.mockito.Mockito.mock(WorkbenchRbac.class);
        org.mockito.Mockito.when(rbac.identity("Bearer fixture")).thenReturn(
                new WorkbenchRbac.Context("operator", java.util.List.of("admin"), java.util.List.of()));
        org.mockito.Mockito.when(rbac.caseSession("operator", "active")).thenReturn(
                new WorkbenchRbac.CaseSession("active", true, 0));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new WorkflowCaseAccessFilter(rbac, null, tasks, history)).build();
        String url = "/api/v1/process-instances";
        var response = mvc.perform(get(url).header("Authorization", "Bearer fixture").header("X-Session-Id", "active").param("incidentId", id.toString()))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString()).contains(selected.failureId())
                .doesNotContain(other.failureId(), unrelated.processInstanceId());
        for (String invalid : java.util.List.of("invalid", "1-1-1-1-1", "")) {
            var malformed = mvc.perform(get(url).header("Authorization", "Bearer fixture").header("X-Session-Id", "active").param("incidentId", invalid))
                    .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertThat(malformed.getContentAsString()).contains("INVALID_INCIDENT_ID");
        }
        mvc.perform(get(url).header("Authorization", "Bearer fixture").header("X-Session-Id", "active").param("incidentId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
        var recovered = recovery.restart(id, inputs(), "supervisor", "scope-recovery", GATEWAY_KEY, "sup", false);
        var recoveredPage = executions.list(null, null, null, null, null, null, false, id, 0, 25);
        assertThat(recoveredPage.totalElements()).isEqualTo(1);
        assertThat(recoveredPage.items()).singleElement().satisfies(item ->
                assertThat(item.processInstanceId()).isEqualTo(recovered.processInstanceId()));
    }

    @Test void scopesChildIncidentsToTheirRootWithoutIncludingOtherFailedStarts() {
        UUID definition = publish("incidentScopedRoot", false);
        var root = executions.start(new StartProcessRequest("incidentScopedRoot", 1, null,
                Map.of("requiredApprover", "alice"), ExecutionOrigin.API, null));
        executions.start(new StartProcessRequest("incidentScopedRoot", 1, null,
                Map.of("requiredApprover", "bob"), ExecutionOrigin.API, null));
        failStart("incidentScopedRoot", ExecutionOrigin.API, "different-start", null);
        var context = new com.uobkh.workflowplatform.executionhistory.ExecutionContext(root.processInstanceId(),
                "child-incident-without-business-reference", definition, "incidentScopedRoot", 1, null);
        UUID id = incidents.record(new com.uobkh.workflowplatform.executionhistory.IncidentInput(context,
                "approvalTask", null, null, "ASYNC_JOB", "ERROR", "TEST_FAILURE", "A safe test failure.",
                null, "test", null, "root-filter:" + UUID.randomUUID()));
        var page = executions.list(null, null, null, null, null, null, true, id, 0, 25);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).singleElement().satisfies(item ->
                assertThat(item.processInstanceId()).isEqualTo(root.processInstanceId()));
    }

    @Test void requiresCredentialsAndRoleAndRetainsFailureAfterUnsuccessfulRecovery() {
        publish("secureRecovery", false);
        var failure = failStart("secureRecovery", ExecutionOrigin.TEST, null, "SECURE-RECOVERY");
        UUID id = UUID.fromString(failure.failureId());
        assertThatThrownBy(() -> recovery.restart(id, inputs(), "spoofed-supervisor", null, null, "sup", false)).hasMessageContaining("authenticated internal");
        assertThatThrownBy(() -> recovery.restart(id, inputs(), "staff", null, GATEWAY_KEY, "tr", false)).hasMessageContaining("supervisor role");
        assertThatThrownBy(() -> recovery.restart(id, new RestartExecutionRequest(Map.of(), null, null, null, false), "sup", null, GATEWAY_KEY, "sup", false))
                .isInstanceOf(RuntimeException.class);
        assertThat(incidents.detail(id).incident().status()).isEqualTo("OPEN");
        assertThat(history.createHistoricProcessInstanceQuery().processDefinitionKey("secureRecovery").count()).isZero();
    }

    @Test void caseStartWithDesignerKeyAndManyVariablesStartsOnceAndRefusesDifferentInput() {
        String key = "pif_workflow_a9ad90da90974ca4bc0b9e1050f95bde";
        publish(key, false);
        Map<String, Object> variables = Map.of("requiredApprover", "alice",
                "pifOrderId", "178e0071-b308-448c-9160-8d3dc4ea9448", "verifier", "trading.representative@example.com",
                "trEmail", "trading.representative@example.com", "trName", "Trading Representative Example",
                "caseNumber", "PIF-202611-0000004", "requestTypeCode", "PIF");
        var request = new StartProcessRequest(key, 1, "PIF-202611-0000004", variables, ExecutionOrigin.CASE, "4004");

        var started = executions.start(request);

        assertThat(started.processInstanceId()).isNotBlank();
        assertThat(executions.start(request).processInstanceId()).isEqualTo(started.processInstanceId());
        assertThatThrownBy(() -> executions.start(new StartProcessRequest(key, 1, "PIF-202611-0000004",
                Map.of("requiredApprover", "bob"), ExecutionOrigin.CASE, "4004")))
                .hasMessageContaining("already used with different workflow input");
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceReferenceType("CASE")
                .processInstanceReferenceId("4004").count()).isEqualTo(1);
    }

    @Test void caseStartIdentityRecordedInTheEarlierRawFormatIsStillRecognised() {
        publish("legacyIdentity", false);
        jdbc.update("""
                INSERT INTO application.case_start_identity(origin_reference, workflow_key, workflow_version, business_key,
                    request_hash, status, created_at, updated_at)
                VALUES ('4005', 'legacyIdentity', 1, 'LEGACY-1', 'legacyIdentity|1|LEGACY-1|{requiredApprover=alice}',
                    'STARTING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);

        var started = executions.start(new StartProcessRequest("legacyIdentity", 1, "LEGACY-1",
                Map.of("requiredApprover", "alice"), ExecutionOrigin.CASE, "4005"));

        assertThat(started.processInstanceId()).isNotBlank();
    }

    @Test void caseRecoveryRequiresCaseApiAndReconcilesExistingHistory() {
        publish("caseRecovery", false);
        var failure = failStart("caseRecovery", ExecutionOrigin.CASE, "987", "CASE-RECOVERY");
        UUID id = UUID.fromString(failure.failureId());
        assertThat(failure.recoveryAction()).isEqualTo("CASE_START");
        assertThatThrownBy(() -> recovery.restart(id, inputs(), "sup", null, GATEWAY_KEY, "sup", false)).hasMessageContaining("Case API");
        var request = new RestartExecutionRequest(Map.of("requiredApprover", "alice"), "987", "caseRecovery", "CASE-RECOVERY", false);
        assertThatThrownBy(() -> recovery.restart(id, request, "sup", null, GATEWAY_KEY, "sup", true)).hasMessageContaining("authenticated internal");
        var recovered = recovery.restart(id, request, "sup", null, CASE_KEY, null, true);
        assertThat(recovered.originReference()).isEqualTo("987");
        assertThat(recovery.restart(id, request, "sup", null, CASE_KEY, null, true).processInstanceId()).isEqualTo(recovered.processInstanceId());
        // Another start for the same case must not create another root: its durable start identity refuses different
        // input before the engine runs, so there is no second start incident to recover.
        assertThatThrownBy(() -> executions.start(new StartProcessRequest("caseRecovery", 1, "CASE-RECOVERY", Map.of(),
                ExecutionOrigin.CASE, "987"))).hasMessageContaining("already used with different workflow input");
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceReferenceType("CASE").processInstanceReferenceId("987").count()).isEqualTo(1);
    }

    @Test void resumesDeadLetterInSameExecutionAndResolvesOnlyAfterSuccess() {
        publish("jobRecovery", true);
        var process = executions.start(new StartProcessRequest("jobRecovery", 1, "JOB-RECOVERY", Map.of()));
        String jobId = management.createJobQuery().processInstanceId(process.processInstanceId()).singleResult().getId();
        management.moveJobToDeadLetterJob(jobId);
        var failure = executions.list("jobRecovery", null, "FAILED", null, null, null, false, 0, 25).items().getFirst();
        assertThat(failure.recoveryAction()).isEqualTo("JOB");
        runtime.setVariable(process.processInstanceId(), "requiredApprover", "bob");
        UUID id = UUID.fromString(failure.failureId());
        var resumed = recovery.restart(id, inputs(), "sup", "trace-job", GATEWAY_KEY, "sup", false);
        assertThat(resumed.processInstanceId()).isEqualTo(process.processInstanceId());
        assertThat(incidents.detail(id).incident().status()).isNotEqualTo("RESOLVED");
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("FAILED");
        assertThat(executions.get(process.processInstanceId()).recoveryStatus()).isEqualTo("RETRY_QUEUED");
        assertThat(deadLetters.list("ACTIVE", 0, 25).items()).anySatisfy(item -> {
            assertThat(item.failureId()).isEqualTo(id.toString());
            assertThat(item.recoveryStatus()).isEqualTo("RETRY_QUEUED");
            assertThat(item.canRetry()).isFalse();
        });
        assertThatThrownBy(() -> recovery.restart(id, inputs(), "sup", null, GATEWAY_KEY, "sup", false)).hasMessageContaining("already retrying");
        var queued = management.createJobQuery().processInstanceId(process.processInstanceId()).singleResult();
        management.executeJob(queued.getId());
        assertThat(tasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult().getAssignee()).isEqualTo("bob");
        assertThat(incidents.detail(id).incident().status()).isEqualTo("RESOLVED");
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("WAITING");
        assertThat(executions.get(process.processInstanceId()).failureId()).isNull();
        assertThat(deadLetters.list("RESOLVED", 0, 25).items()).anySatisfy(item -> {
            assertThat(item.failureId()).isEqualTo(id.toString());
            assertThat(item.recoveryStatus()).isEqualTo("RESOLVED");
            assertThat(item.canRetry()).isFalse();
        });
        assertThat(history.createHistoricProcessInstanceQuery().processDefinitionKey("jobRecovery").count()).isEqualTo(1);
    }

    @Test void repeatedDeadLetterIsRecordedAndSuccessfulJobDoesNotHideOtherErrors() {
        publish("repeatedDeadLetter", true);
        var process = executions.start(new StartProcessRequest("repeatedDeadLetter", 1, "DLQ-REPEATED", Map.of(), ExecutionOrigin.CASE, "444"));
        String jobId = management.createJobQuery().processInstanceId(process.processInstanceId()).singleResult().getId();
        management.moveJobToDeadLetterJob(jobId);
        UUID id = UUID.fromString(executions.get(process.processInstanceId()).failureId());
        recovery.restart(id, inputs(), "sup", null, GATEWAY_KEY, "sup", false);
        assertThatThrownBy(() -> management.executeJob(jobId)).isInstanceOf(RuntimeException.class);
        management.moveJobToDeadLetterJob(jobId);
        assertThat(incidents.detail(id).incident().status()).isEqualTo("DEAD_LETTERED");
        assertThat(incidents.detail(id).events().stream().filter(event -> "DEAD_LETTERED".equals(event.action())).count()).isGreaterThanOrEqualTo(2);
        var listed = deadLetters.list("ACTIVE", 0, 100).items().stream().filter(item -> item.failureId().equals(id.toString())).findFirst().orElseThrow();
        assertThat(listed.origin()).isEqualTo("CASE");
        assertThat(listed.originReference()).isEqualTo("444");
        assertThat(listed.canRetry()).isTrue();
        var context = new com.uobkh.workflowplatform.executionhistory.ExecutionContext(process.processInstanceId(), process.processInstanceId(),
                UUID.fromString(process.workflowDefinitionId()), process.workflowKey(), process.workflowVersion(), process.businessKey());
        UUID other = incidents.record(new com.uobkh.workflowplatform.executionhistory.IncidentInput(context, "other-step", null, null,
                "COMMAND", "ERROR", "OTHER_ERROR", "Another workflow action failed", null, "test", null, "other:" + UUID.randomUUID()));
        runtime.setVariable(process.processInstanceId(), "requiredApprover", "bob");
        recovery.restart(id, inputs(), "sup", null, GATEWAY_KEY, "sup", false);
        management.executeJob(jobId);
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("FAILED");
        incidents.recovered(other, process.processInstanceId(), "test", null, "Other action succeeded");
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("WAITING");
    }

    @Test void childDeadLetterProjectsErrorOntoRootAndRetainsRootCaseLink() {
        var child = definitions.create(new CreateWorkflowRequest("DLQ child", "dlqChild", WorkflowType.REUSABLE, null), "test");
        String xml = BpmnFixtures.reusableUserTask("dlqChild", "Child approval")
                .replace("<bpmn:userTask ", "<bpmn:userTask flowable:async=\"true\" ");
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(xml, child.draft().lockVersion()), "test");
        definitions.publish(child.definition().id(), "test");
        var parent = definitions.create(new CreateWorkflowRequest("DLQ parent", "dlqParent", WorkflowType.MAIN, null), "test");
        definitions.saveDraft(parent.definition().id(), new SaveDraftRequest(BpmnFixtures.parent("dlqParent", "call", child.definition().id(), 1), parent.draft().lockVersion()), "test");
        definitions.publish(parent.definition().id(), "test");
        var process = executions.start(new StartProcessRequest("dlqParent", 1, "CA-CHILD", Map.of("requestId", "child"), ExecutionOrigin.CASE, "555"));
        var childProcess = runtime.createProcessInstanceQuery().superProcessInstanceId(process.processInstanceId()).singleResult();
        String job = management.createJobQuery().processInstanceId(childProcess.getId()).singleResult().getId();
        management.moveJobToDeadLetterJob(job);
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("FAILED");
        assertThat(executions.get(childProcess.getId()).status()).isEqualTo("FAILED");
        var item = deadLetters.list("ACTIVE", 0, 100).items().stream().filter(row -> childProcess.getId().equals(row.processInstanceId())).findFirst().orElseThrow();
        assertThat(item.originReference()).isEqualTo("555");
        assertThat(item.businessKey()).isEqualTo("CA-CHILD");
        recovery.restart(UUID.fromString(item.failureId()), inputs(), "sup", null, GATEWAY_KEY, "sup", false);
        management.executeJob(job);
        assertThat(executions.get(process.processInstanceId()).status()).isEqualTo("WAITING");
    }

    @Test void mergesFailureAndNativeHistoryPagesWithoutDuplicatesAndFiltersOrigins() {
        publish("pagedRecovery", false);
        var failedA=failStart("pagedRecovery", ExecutionOrigin.TEST, null, "FAIL-A");
        var success=executions.start(new StartProcessRequest("pagedRecovery", 1, "SUCCESS-B", Map.of("requiredApprover", "alice"), ExecutionOrigin.API, null));
        var failedC=failStart("pagedRecovery", ExecutionOrigin.CASE, "654", "FAIL-C");
        // Application incident instants and Flowable Date timestamps have different precision.
        var started=history.createHistoricProcessInstanceQuery().processInstanceId(success.processInstanceId()).singleResult().getStartTime().toInstant();
        jdbc.update("UPDATE application.execution_incident SET last_occurred_at=? WHERE id=?",java.sql.Timestamp.from(started.minusSeconds(1)),UUID.fromString(failedA.failureId()));
        jdbc.update("UPDATE application.execution_incident SET last_occurred_at=? WHERE id=?",java.sql.Timestamp.from(started.plusSeconds(1)),UUID.fromString(failedC.failureId()));
        var first = executions.list("pagedRecovery", null, null, null, null, null, false, 0, 1);
        var second = executions.list("pagedRecovery", null, null, null, null, null, false, 1, 1);
        var third = executions.list("pagedRecovery", null, null, null, null, null, false, 2, 1);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(java.util.List.of(first.items().getFirst().businessKey(), second.items().getFirst().businessKey(), third.items().getFirst().businessKey()))
                .containsExactly("FAIL-C", "SUCCESS-B", "FAIL-A");
        // Native history has millisecond precision; assert the reported timestamps rather than call order.
        assertThat(java.util.List.of(first.items().getFirst().startedAt(), second.items().getFirst().startedAt(), third.items().getFirst().startedAt()))
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(executions.list("pagedRecovery", null, "FAILED", ExecutionOrigin.TEST, null, null, true, 0, 25).items()).hasSize(1);
        assertThat(executions.list("pagedRecovery", null, "COMPLETED", null, null, null, false, 0, 25).items()).isEmpty();
    }

    @Test void failedHttpRecoveryRecordsSafeEvidenceAfterTransactionRollback() {
        publish("retryFailureAudit", false);
        var failure = failStart("retryFailureAudit", ExecutionOrigin.TEST, null, "RETRY-AUDIT");
        UUID id = UUID.fromString(failure.failureId());
        var servlet = new org.springframework.mock.web.MockHttpServletRequest();
        servlet.setAttribute("traceId", "trace-recovery-failure");
        assertThatThrownBy(() -> controller.restart(id, new RestartExecutionRequest(Map.of(), null, null, null, false),
                GATEWAY_KEY, "sup", "operator", servlet)).isInstanceOf(RuntimeException.class);
        var detail = incidents.detail(id);
        assertThat(detail.incident().status()).isEqualTo("OPEN");
        assertThat(detail.incident().attemptCount()).isEqualTo(2);
        assertThat(detail.events()).extracting(event -> event.action()).contains("RECURRED");
        assertThat(detail.events().toString()).doesNotContain("requiredApprover", "stackTrace");
        assertThatThrownBy(() -> controller.restart(id, inputs(), null, "sup", "forged", servlet)).hasMessageContaining("authenticated internal");
        assertThat(incidents.detail(id).incident().attemptCount()).isEqualTo(2);
    }

    @Test void serializesConcurrentCaseRecoveryAndReturnsOneInstance() throws Exception {
        publish("concurrentRecovery", false);
        var failure = failStart("concurrentRecovery", ExecutionOrigin.CASE, "2468", "CASE-CONCURRENT");
        UUID id = UUID.fromString(failure.failureId());
        var request = new RestartExecutionRequest(Map.of("requiredApprover", "alice"), "2468", "concurrentRecovery", "CASE-CONCURRENT", false);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> recovery.restart(id, request, "sup", "concurrent-1", CASE_KEY, null, true));
            var second = pool.submit(() -> recovery.restart(id, request, "sup", "concurrent-2", CASE_KEY, null, true));
            assertThat(first.get(15, java.util.concurrent.TimeUnit.SECONDS).processInstanceId())
                    .isEqualTo(second.get(15, java.util.concurrent.TimeUnit.SECONDS).processInstanceId());
        }
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceReferenceType("CASE").processInstanceReferenceId("2468").count()).isEqualTo(1);
    }

    @Test void obsoleteCaseRestartRouteIsNotRegistered() {
        assertThat(requestMappingHandlerMapping.getHandlerMethods().keySet())
                .noneMatch(mapping -> mapping.getPatternValues().stream().anyMatch(path -> path.endsWith("/restart-case")));
    }

    @Test void httpBindingAllowsOmittedOptionalLegacyFlagWithoutBypassingAuthorization() throws Exception {
        try (var client = java.net.http.HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port + "/api/v1/process-instances/failures/00000000-0000-0000-0000-000000000000/";
            var unauthorized = java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "restart"))
                    .header("Content-Type", "application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"));
            assertThat(client.send(unauthorized.build(), java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
            String internal = "http://localhost:" + port + "/api/v1/internal/case-workflows/failures/00000000-0000-0000-0000-000000000000/restart";
            var caseRequest = java.net.http.HttpRequest.newBuilder(java.net.URI.create(internal))
                    .header("Content-Type", "application/json").header("X-Case-Service-Key", CASE_KEY)
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"variables\":{},\"caseId\":\"42\",\"workflowKey\":\"caseFlow\",\"businessKey\":\"CASE-42\"}"));
            var response = client.send(caseRequest.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(404);
            assertThat(response.body()).contains("EXECUTION_FAILURE_NOT_FOUND");
        }
    }
}
