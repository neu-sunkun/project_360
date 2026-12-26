package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.InternalCaseController;
import com.uobkh.caseapi.access.InternalServiceTrust;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.workflow.CaseRecoveryAuthorization;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import jakarta.validation.Validation;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** V15 idempotent intake and the service status route's binding, transitions and dedupe, on PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
class ExternalCasePostgresTest {
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18.6-alpine3.23");
    static final Instant NOW = Instant.parse("2026-11-10T02:00:00Z");
    JdbcTemplate jdbc; WorkflowServiceClient workflows; CaseService service;

    @BeforeEach void setup() {
        var owner = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        new JdbcTemplate(owner).execute("DROP SCHEMA IF EXISTS case_application CASCADE");
        Flyway.configure().dataSource(owner).defaultSchema("case_application").schemas("case_application")
                .target("21").locations("classpath:db/migration").load().migrate();
        var source = new DriverManagerDataSource(postgres.getJdbcUrl() + (postgres.getJdbcUrl().contains("?") ? "&" : "?")
                + "currentSchema=case_application", postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(source);
        var at = Timestamp.from(NOW);
        long type = jdbc.queryForObject("INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES('PIF_ORDER','PIF order','pifOrder','fixture',?,'fixture',?) RETURNING id", Long.class, at, at);
        jdbc.update("""
                INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at)
                VALUES('PIF','PIF','pifOrder','fixture',?,'fixture',?), ('EMPTY','Empty','pifOrder','fixture',?,'fixture',?)
                """, at, at, at, at);
        Flyway.configure().dataSource(owner).defaultSchema("case_application").schemas("case_application")
                .locations("classpath:db/migration").load().migrate();
        jdbc.update("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,'PIF',DATE '2026-01-01','fixture',?)", type, at);
        workflows = mock(WorkflowServiceClient.class);
        service = new CaseService(jdbc, new CaseNumberAllocator(jdbc), workflows, new ObjectMapper(),
                Clock.fixed(NOW, ZoneOffset.UTC), new TransactionTemplate(new DataSourceTransactionManager(source)));
    }

    CaseService.ExternalCase intake(String order) {
        return service.createForExternal("pif-service", order, "PIF", new CaseDtos.CreateCaseRequest("PIF_ORDER",
                Map.of("pifOrderId", order, "trEmail", "tr.one@example.com", "trCode", "T042")), "service:pif-service");
    }

    @Test void externalCaseStartsWorkflowWithOrigin() {
        stubStart();
        long id = intake("origin").item().id();
        verify(workflows).start(anyString(), anyString(), eq(id), argThat(vars ->
                "pif-service".equals(vars.get("caseSource")) && "PIF".equals(vars.get("caseApplication"))));
        assertThat(jdbc.queryForObject("SELECT external_application FROM business_case WHERE id=?", String.class, id))
                .isEqualTo("PIF");
        assertThat(service.externalOrigin(id).reference()).isEqualTo("origin");
    }

    @Test void replayWithDifferentApplicationNameConflicts() {
        stubStart();
        intake("reused");
        assertThatThrownBy(() -> service.createForExternal("pif-service", "reused", "Other",
                new CaseDtos.CreateCaseRequest("PIF_ORDER", Map.of()), "service:pif-service"))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("EXTERNAL_REFERENCE_REUSED"));
    }

    @Test void v22DefinesTheEightPifFieldsAndLeavesOtherTypesEmpty() {
        var fields = List.of("pifOrderId", "verifier", "trCode", "trName", "trEmail", "pifNotificationTo",
                "pifNotificationRecipientName", "isEAM");
        for (String type : List.of("PIF", "PIF_ORDER")) {
            assertThat(jdbc.queryForList("""
                    SELECT jsonb_array_elements_text(payload_fields) FROM request_type WHERE code=?
                    """, String.class, type)).containsExactlyElementsOf(fields);
        }
        assertThat(jdbc.queryForObject("SELECT payload_fields::text FROM request_type WHERE code='EMPTY'", String.class))
                .isEqualTo("[]");
        var payload = new LinkedHashMap<String, Object>();
        fields.forEach(field -> payload.put(field, field.equals("isEAM") ? false : field));
        stubStart();
        service.createForExternal("pif-service", "all-fields", "PIF",
                new CaseDtos.CreateCaseRequest("PIF_ORDER", payload), "service:pif-service");
        verify(workflows).start(anyString(), anyString(), anyLong(), argThat(vars ->
                vars.entrySet().containsAll(payload.entrySet())));
    }

    @Test void bothCreateRoutesRejectUndefinedFieldsBeforePersistingOrAllocating() throws Exception {
        var recovery = mock(CaseRecoveryAuthorization.class);
        var trust = mock(InternalServiceTrust.class);
        when(trust.requireCaseCreate(any(), eq("PIF_ORDER"))).thenReturn("service:pif-service");
        var oversizedPayload = new LinkedHashMap<String, Object>();
        for (int field = 0; field < 101; field++) oversizedPayload.put("field" + field, "never-echo-this-value");
        var oversizedRequest = new ObjectMapper().writeValueAsString(Map.of(
                "requestTypeCode", "PIF_ORDER", "externalReference", "oversized", "applicationName", "PIF",
                "payload", oversizedPayload));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service, recovery),
                    new InternalCaseController(service, recovery, trust, factory.getValidator()))
                    .setControllerAdvice(new GlobalExceptionHandler()).build();
            for (String path : List.of("/api/v1/cases", "/api/v1/internal/cases")) {
                mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("""
                        {"requestTypeCode":"PIF_ORDER","externalReference":"invalid","applicationName":"PIF",
                         "payload":{"trName":"Alice","approvalRoute":"never-echo-this-value"}}
                        """)).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("UNDEFINED_CASE_FIELD"))
                        .andExpect(jsonPath("$.message").value("Undefined case fields: approvalRoute"));
                mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(oversizedRequest))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("UNDEFINED_CASE_FIELD"))
                        .andExpect(jsonPath("$.message").value("Undefined case fields: field0, field1, field2, field3, field4, …"));
            }
        }
        assertThat(count("SELECT count(*) FROM business_case")).isZero();
        assertThat(count("SELECT count(*) FROM case_number_counter")).isZero();
        verifyNoInteractions(workflows);
    }

    @Test void requestTypeWithoutFieldsAcceptsOnlyEmptyData() {
        jdbc.update("""
                INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at)
                SELECT id,1,'EMP',DATE '2026-01-01','fixture',? FROM request_type WHERE code='EMPTY'
                """, Timestamp.from(NOW));
        assertThatThrownBy(() -> service.create(new CaseDtos.CreateCaseRequest("EMPTY", Map.of("trCode", "T042")), "user"))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("UNDEFINED_CASE_FIELD"));
        stubStart();
        assertThat(service.create(new CaseDtos.CreateCaseRequest("EMPTY", Map.of()), "user").payload()).isEmpty();
    }

    @Test void replayFiltersLegacyStoredDataAndIgnoresTheReplayedPayload() {
        long id = intake("legacy-data").item().id();
        jdbc.update("""
                UPDATE business_case SET payload=payload || '{"approvalRoute":"old","__reusableOverrides":{}}'::jsonb WHERE id=?
                """, id);
        clearInvocations(workflows);
        stubStart();
        assertThat(service.createForExternal("pif-service", "legacy-data", "PIF",
                new CaseDtos.CreateCaseRequest("PIF_ORDER", Map.of("newUndefinedField", "ignored")),
                "service:pif-service").created()).isFalse();
        verify(workflows).start(anyString(), anyString(), eq(id), argThat(vars ->
                vars.containsKey("pifOrderId") && !vars.containsKey("approvalRoute") && !vars.containsKey("__reusableOverrides")));
    }

    @Test void legacyExternalCaseWithoutNameFallsBackToSource() {
        long id = intake("legacy").item().id();
        jdbc.update("UPDATE business_case SET external_application=NULL WHERE id=?", id);
        clearInvocations(workflows);
        stubStart();
        assertThat(intake("legacy").created()).isFalse();
        verify(workflows).start(anyString(), anyString(), eq(id), argThat(vars ->
                "pif-service".equals(vars.get("caseApplication"))));
    }

    private void stubStart() {
        when(workflows.start(anyString(), anyString(), anyLong(), anyMap()))
                .thenReturn(new WorkflowServiceClient.StartedWorkflow("proc-1", "def-1", "pifOrder", 1, "RUNNING"));
    }

    long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }

    @Test void aRepeatedOrderReturnsTheSameCaseAndStartsOneWorkflow() {
        when(workflows.start(eq("pifOrder"), anyString(), anyLong(), anyMap()))
                .thenReturn(new WorkflowServiceClient.StartedWorkflow("proc-1", "def-1", "pifOrder", 1, "RUNNING"),
                        new WorkflowServiceClient.StartedWorkflow("proc-2", "def-1", "pifOrder", 1, "RUNNING"));
        var first = intake("order-1");
        assertThat(first.created()).isTrue();
        assertThat(first.item().createdBy()).isEqualTo("service:pif-service");
        assertThat(first.item().payload()).containsEntry("trEmail", "tr.one@example.com");
        assertThat(first.item().workflow().workflowInstanceId()).isEqualTo("proc-1");
        var again = intake("order-1");
        assertThat(again.created()).isFalse();
        assertThat(again.item().id()).isEqualTo(first.item().id());
        verify(workflows, times(1)).start(anyString(), anyString(), anyLong(), anyMap());
        assertThat(count("SELECT count(*) FROM business_case")).isEqualTo(1);
        assertThat(intake("order-2").item().id()).isNotEqualTo(first.item().id());
    }

    @Test void aFailedStartIsReconciledByTheStableStartCommand() {
        when(workflows.start(anyString(), anyString(), anyLong(), anyMap()))
                .thenThrow(new WorkflowServiceClient.WorkflowServiceUnavailableException("Workflow could not start.", null));
        var first = intake("order-3");
        assertThat(first.item().workflow().status()).isEqualTo("PENDING_START");
        assertThat(first.item().workflow().lastError()).isEqualTo("Workflow could not start.");
        var again = intake("order-3");
        assertThat(again.created()).isFalse();
        assertThat(again.item().workflow().lastError()).isEqualTo("Workflow could not start.");
        verify(workflows, times(2)).start(anyString(), anyString(), anyLong(), anyMap());
    }

    @Test void concurrentRepeatsOpenOneCase() throws Exception {
        when(workflows.start(anyString(), anyString(), anyLong(), anyMap()))
                .thenReturn(new WorkflowServiceClient.StartedWorkflow("proc-r", "def-1", "pifOrder", 1, "RUNNING"));
        var pool = Executors.newFixedThreadPool(4);
        try {
            var gate = new CountDownLatch(1);
            var calls = new ArrayList<Future<CaseService.ExternalCase>>();
            for (int i = 0; i < 4; i++) calls.add(pool.submit(() -> { gate.await(); return intake("order-race"); }));
            gate.countDown();
            var ids = new HashSet<Long>(); int created = 0;
            for (var call : calls) { var result = call.get(30, TimeUnit.SECONDS); ids.add(result.item().id()); if (result.created()) created++; }
            assertThat(ids).hasSize(1);
            assertThat(created).isEqualTo(1);
        } finally { pool.shutdownNow(); }
        verify(workflows, atLeastOnce()).start(anyString(), anyString(), anyLong(), anyMap());
    }

    CaseDtos.ServiceWorkflowStatusRequest workflowStatus(String business, String workflow, String process, String key) {
        return new CaseDtos.ServiceWorkflowStatusRequest(business, workflow, "Step", process, key);
    }

    @Test void workflowStatusChecksTheBindingAllowsReturnAndRefusesReopening() {
        when(workflows.start(anyString(), anyString(), anyLong(), anyMap()))
                .thenReturn(new WorkflowServiceClient.StartedWorkflow("proc-1", "def-1", "pifOrder", 1, "RUNNING"));
        long id = intake("order-4").item().id();
        long history = count("SELECT count(*) FROM case_status_history WHERE case_id=?", id);

        assertThatThrownBy(() -> service.updateWorkflowStatusFromWorkflow(id, workflowStatus("PROCESSING", "RUNNING", "proc-other", null), "workflow-service"))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("CASE_PROCESS_MISMATCH"));
        assertThatThrownBy(() -> service.updateWorkflowStatusFromWorkflow(999_999, workflowStatus("PROCESSING", "RUNNING", "proc-1", null), "workflow-service"))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("CASE_NOT_FOUND"));

        assertThat(service.updateWorkflowStatusFromWorkflow(id, workflowStatus("PROCESSING", "RUNNING", "proc-1", null), "workflow-service").status())
                .isEqualTo("PROCESSING");
        assertThat(service.updateWorkflowStatusFromWorkflow(id, workflowStatus("RETURNED", "RUNNING", "proc-1", null), "workflow-service").status())
                .isEqualTo("RETURNED");
        long afterReturn = count("SELECT count(*) FROM case_status_history WHERE case_id=?", id);
        assertThat(afterReturn).isEqualTo(history + 2);
        // A repeat (a retried job, a lost response) is acknowledged without another history row.
        service.updateWorkflowStatusFromWorkflow(id, workflowStatus("RETURNED", "RUNNING", "proc-1", null), "workflow-service");
        assertThat(count("SELECT count(*) FROM case_status_history WHERE case_id=?", id)).isEqualTo(afterReturn);
        // RETURNED is a configured business stage, not universally terminal; a compatible process may resume it.
        assertThat(service.updateWorkflowStatusFromWorkflow(id, workflowStatus("IN_PROGRESS", "RUNNING", "proc-1", null), "workflow-service").status())
                .isEqualTo("IN_PROGRESS");
        assertThat(service.get(id).status()).isEqualTo("IN_PROGRESS");
        assertThat(service.updateWorkflowStatusFromWorkflow(id, workflowStatus("COMPLETED", "COMPLETED", "proc-1", null), "workflow-service")
                .workflow().status()).isEqualTo("COMPLETED");
    }

    @Test void aStatusDuringStartBindsTheProcessOnlyForTheCasesOwnNumber() {
        when(workflows.start(anyString(), anyString(), anyLong(), anyMap()))
                .thenThrow(new WorkflowServiceClient.WorkflowServiceUnavailableException("Workflow could not start.", null));
        var pending = intake("order-5").item();
        assertThatThrownBy(() -> service.updateWorkflowStatusFromWorkflow(pending.id(), workflowStatus("PROCESSING", "RUNNING", "proc-5", "PIF-OTHER"), "workflow-service"))
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.code()).isEqualTo("CASE_PROCESS_MISMATCH"));
        var bound = service.updateWorkflowStatusFromWorkflow(pending.id(), workflowStatus("PROCESSING", "RUNNING", "proc-5", pending.caseNumber()), "workflow-service");
        assertThat(bound.workflow().workflowInstanceId()).isEqualTo("proc-5");
        // Once bound, only that process may report.
        assertThatThrownBy(() -> service.updateWorkflowStatusFromWorkflow(pending.id(), workflowStatus("COMPLETED", "COMPLETED", "proc-6", pending.caseNumber()), "workflow-service"))
                .isInstanceOf(ApiException.class);
    }
}
