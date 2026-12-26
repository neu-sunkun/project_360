package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.messaging.Outbox;
import com.uobkh.pif.messaging.OutboxRepository;
import com.uobkh.pif.portal.PortalNoticeRepository;
import com.uobkh.pif.sending.EmailPlanner;
import com.uobkh.pif.sending.NotificationSender;
import com.uobkh.pif.workflow.HandledTaskRepository;
import com.uobkh.pif.workflow.TaskHandler;
import com.uobkh.pif.workflow.TaskMessages.TaskRequest;
import com.uobkh.pif.workflow.TaskMessages.TaskResult;
import com.uobkh.pif.workflow.WorkflowClients;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The dev-only EAM / client approval stage against real PostgreSQL: the approval, its workflow decision and its audit
 * are stored together, then the decision is delivered. Workflow Service is mocked.
 */
@Testcontainers(disabledWithoutDocker = true)
class ApprovalServiceIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-11-26T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String ACTOR = "tester@uobkh.com";
    private static final String WORKFLOW_ACTOR =
            "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String PROOF = "Bearer synthetic.proof.token";
    private static final String SHARED_TASK = "Activity_pifEitherApproval";
    private static final String TEST_INBOX = "pif-test@example.com";
    private static DriverManagerDataSource dataSource;
    private static JdbcClient jdbc;

    private final WorkflowClients workflow = mock(WorkflowClients.class);
    private OrderRepository orders;
    private ApprovalService service;
    private TransactionTemplate transactions;
    private PifProperties properties;

    @BeforeAll static void migrate() {
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).schemas("pif").defaultSchema("pif").load().migrate();
        dataSource.setSchema("pif");
        jdbc = JdbcClient.create(dataSource);
    }

    @BeforeEach void reset() {
        for (String table : List.of("pif_order_approval", "order_audit_event", "pif_workflow_decision", "handled_task",
                "message_outbox", "pif_order", "inbound_email")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        orders = new OrderRepository(jdbc, JSON);
        properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("pif", PifProperties.class);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        service = new ApprovalService(orders, new ApprovalRepository(jdbc), new WorkflowDecisionRepository(jdbc, JSON),
                new OrderAuditRepository(jdbc, JSON), workflow, transactions, properties, CLOCK);
        when(workflow.prepareDecision(anyString(), anyString(), anyLong(), anyMap(), anyString()))
                .thenAnswer(call -> decision(call.getArgument(0), call.getArgument(1), call.getArgument(2),
                        call.getArgument(3), call.getArgument(4)));
        when(workflow.prepareAssignedDecision(anyString(), anyString(), anyLong(), anyMap(), anyString()))
                .thenAnswer(call -> decision(call.getArgument(0), call.getArgument(1), call.getArgument(2),
                        call.getArgument(3), call.getArgument(4)));
        when(workflow.deliverDecision(any())).thenReturn(WorkflowClients.Recorded.COMPLETED);
    }

    @Test
    void approvalRequestQueuesOnlyPinnedMinimalEmailsToTheDevInboxAndDeduplicatesRetries() {
        UUID order = eamOrder("proc-eam", 41L, NOW, "Client One", "Client Two");
        TaskHandler handler = taskHandler(true, TEST_INBOX);
        TaskRequest request = approvalRequest(order, "proc-eam", 41L, 1);
        assertThat(handle(handler, request).variables()).containsExactlyEntriesOf(Map.of("pifEamApprovalEmailOutcome", "QUEUED"));
        assertThat(handle(handler, request).variables()).containsEntry("pifEamApprovalEmailOutcome", "QUEUED");
        assertThat(handle(handler, approvalRequest(order, "proc-eam", 41L, 1)).variables())
                .containsEntry("pifEamApprovalEmailOutcome", "QUEUED");

        var emails = approvalEmails().stream().map(JSON::readTree).toList();
        String reference = orders.reference(order);
        assertThat(emails).extracting(email -> email.path("data").path("approver").asString())
                .containsExactly("EAM", "client", "client");
        assertThat(emails).allSatisfy(email -> {
            assertThat(email.path("template")).isEqualTo(JSON.readTree("{\"key\":\"pif.eam-approval-request\",\"version\":1}"));
            assertThat(email.path("recipients")).isEqualTo(JSON.readTree(
                    "{\"to\":[{\"email\":\"pif-test@example.com\",\"name\":\"PIF approval test\"}]}"));
            assertThat(email.path("data").size()).isEqualTo(2);
            assertThat(email.path("data").path("orderReference").asString()).isEqualTo(reference);
        });
        assertThat(jdbc.sql("SELECT event_type FROM order_audit_event").query(String.class).list())
                .containsExactly("EAM_APPROVAL_REQUESTS_QUEUED");
    }

    @Test
    void approvalRequestFailsClosedWithoutSendingWhenDevOrRecipientOrCasePreconditionsFail() {
        UUID eam = eamOrder("proc-eam", 41L, NOW, "Client One");
        TaskRequest request = approvalRequest(eam, "proc-eam", 41L, 1);
        assertThat(handle(taskHandler(false, TEST_INBOX), request).errorCode()).isEqualTo("APPROVAL_TEST_DISABLED");
        assertThat(handle(taskHandler(true, ""), request).errorCode()).isEqualTo("APPROVAL_TEST_RECIPIENT_REQUIRED");

        TaskHandler handler = taskHandler(true, TEST_INBOX);
        assertThat(handle(handler, approvalRequest(eam, "wrong-instance", 41L, 1)).errorCode()).isEqualTo("CASE_MISMATCH");
        assertThat(handle(handler, approvalRequest(eam, "proc-eam", 42L, 1)).errorCode()).isEqualTo("CASE_MISMATCH");
        assertThat(handle(handler, approvalRequest(eam, "proc-eam", 41L, 2)).errorCode()).isEqualTo("ORDER_NOT_SENT");
        UUID nonEam = sentOrder("proc-client", 43L, NOW, "Client Two");
        assertThat(handle(handler, approvalRequest(nonEam, "proc-client", 43L, 1)).errorCode()).isEqualTo("ORDER_NOT_EAM");
        assertThat(approvalEmails()).isEmpty();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM handled_task").query(Integer.class).single()).isZero();
    }

    @ParameterizedTest
    @EnumSource(ApprovalKind.class)
    void eitherPageCompletesTheSharedTaskEvenWithMoreRecentNonEamSends(ApprovalKind winner) {
        UUID eam = eamOrder("proc-eam", 41L, NOW.minusSeconds(60), "EAM Client");
        assertThat(handle(taskHandler(true, TEST_INBOX), approvalRequest(eam, "proc-eam", 41L, 1)).outcome())
                .isEqualTo(TaskResult.COMPLETED);
        for (int i = 0; i <= ApprovalService.PENDING_SCAN; i++) {
            sentOrder("non-eam-" + i, 100L + i, NOW.plusSeconds(i), "Client " + i);
        }
        when(workflow.waiting(SHARED_TASK, "proc-eam", 41L)).thenReturn(true);

        for (ApprovalKind kind : ApprovalKind.values()) {
            assertThat(service.pending(kind)).map(ApprovalService.PendingOrder::orderId).hasValue(eam);
        }
        assertThat(service.approve(winner, eam, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isEqualTo(new ApprovalService.Approval(eam, winner.path(), NOW, ACTOR, "COMPLETED"));
        verify(workflow).prepareAssignedDecision(SHARED_TASK, "proc-eam", 41L, ApprovalService.APPROVED, WORKFLOW_ACTOR);
        assertThat(service.approve(winner, eam, ACTOR, WORKFLOW_ACTOR, PROOF).workflow()).isEqualTo("ALREADY_COMPLETED");
        assertThatThrownBy(() -> service.approve(winner.other(), eam, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_PENDING_APPROVAL"));
        for (ApprovalKind kind : ApprovalKind.values()) assertThat(service.pending(kind)).isEmpty();
        assertThat(jdbc.sql("SELECT kind FROM pif_order_approval").query(String.class).list()).containsExactly(winner.name());
        assertThat(jdbc.sql("SELECT client_accepted_at IS NOT NULL FROM pif_order WHERE id = :id")
                .param("id", eam).query(Boolean.class).single()).isEqualTo(winner == ApprovalKind.CLIENT);
    }

    @Test
    void racingApprovalKindsStoreOnlyOneApprovalDecision() throws Exception {
        UUID order = eamOrder("proc-eam", 41L, NOW, "Client One");
        handle(taskHandler(true, TEST_INBOX), approvalRequest(order, "proc-eam", 41L, 1));
        var readers = new CountDownLatch(2);
        doAnswer(call -> {
            readers.countDown();
            assertThat(readers.await(10, TimeUnit.SECONDS)).isTrue();
            return decision(call.getArgument(0), call.getArgument(1), call.getArgument(2),
                    call.getArgument(3), call.getArgument(4));
        }).when(workflow).prepareAssignedDecision(eq(SHARED_TASK), eq("proc-eam"), eq(41L), anyMap(), anyString());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var eam = workers.submit(() -> approveAndReadOutcome(ApprovalKind.EAM, order));
            var client = workers.submit(() -> approveAndReadOutcome(ApprovalKind.CLIENT, order));
            assertThat(List.of(eam.get(15, TimeUnit.SECONDS), client.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("COMPLETED", "NOT_PENDING_APPROVAL");
        }
        verify(workflow, times(1)).deliverDecision(any());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order_approval").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_workflow_decision").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void anUnassignedTesterCannotReserveTheSharedApproval() {
        UUID order = eamOrder("proc-eam", 41L, NOW, "Client One");
        handle(taskHandler(true, TEST_INBOX), approvalRequest(order, "proc-eam", 41L, 1));
        when(workflow.prepareAssignedDecision(eq(SHARED_TASK), eq("proc-eam"), eq(41L), anyMap(), eq("other-actor")))
                .thenThrow(new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "APPROVAL_NOT_GRANTED",
                        "Only the assigned tester can approve this order"));

        assertThatThrownBy(() -> service.approve(ApprovalKind.CLIENT, order, "other@example.com", "other-actor", PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("APPROVAL_NOT_GRANTED"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order_approval").query(Integer.class).single()).isZero();
        assertThat(service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF).workflow()).isEqualTo("COMPLETED");
    }

    @Test
    void approvingAClientOrderStoresTheApprovalDecisionAndAuditThenCompletesTheTask() {
        UUID order = sentOrder("proc-1", 41L, NOW.minusSeconds(600), "Lim Wei Jie", "Rajesh Kumar");

        ApprovalService.Approval approval = service.approve(ApprovalKind.CLIENT, order, ACTOR, WORKFLOW_ACTOR, PROOF);

        assertThat(approval).isEqualTo(new ApprovalService.Approval(order, "client", NOW, ACTOR, "COMPLETED"));
        verify(workflow).prepareDecision(eq("Activity_pifClientApproval"), eq("proc-1"), eq(41L),
                eq(Map.of("pifApproval", "APPROVED")), eq(WORKFLOW_ACTOR));
        assertThat(jdbc.sql("SELECT decision || ':' || (delivered_at IS NOT NULL) FROM pif_workflow_decision")
                .query(String.class).single()).isEqualTo("CLIENT_APPROVE:true");
        assertThat(jdbc.sql("SELECT event_type || ':' || actor FROM order_audit_event").query(String.class).list())
                .containsExactly("CLIENT_APPROVED:" + ACTOR);
        assertThat(jdbc.sql("SELECT client_accepted_at FROM pif_order").query(Timestamp.class).single().toInstant())
                .isEqualTo(NOW);
    }

    @Test
    void theCurrentPendingOrderIsTheNewestSentOneWhoseWorkflowWaitsAtThatApproval() {
        sentOrder("proc-old", 1L, NOW.minusSeconds(3600), "Old Client");
        UUID waiting = sentOrder("proc-mid", 2L, NOW.minusSeconds(1800), "Lim Wei Jie", "Rajesh Kumar");
        sentOrder("proc-new", 3L, NOW.minusSeconds(60), "Not Waiting");
        when(workflow.waiting("Activity_pifEamApproval", "proc-new", 3L)).thenReturn(false);
        when(workflow.waiting("Activity_pifEamApproval", "proc-mid", 2L)).thenReturn(true);
        when(workflow.waiting("Activity_pifEamApproval", "proc-old", 1L)).thenReturn(true);

        assertThat(service.pending(ApprovalKind.EAM)).hasValueSatisfying(pending -> {
            assertThat(pending.orderId()).isEqualTo(waiting);
            assertThat(pending.reference()).matches("PIF-\\d{4}-\\d{2}-\\d{4}");
            assertThat(pending.caseNumber()).isEqualTo("PIF-CASE-2");
            assertThat(pending.clientNames()).isEqualTo("Lim Wei Jie, Rajesh Kumar");
            assertThat(pending.sentAt()).isEqualTo(NOW.minusSeconds(1800));
            assertThat(pending.version()).isEqualTo(1);
        });
        assertThat(service.pending(ApprovalKind.CLIENT)).as("nothing waits at the client approval").isEmpty();
    }

    @Test
    void anOrderWhoseApprovalOfThatKindIsRecordedIsNoLongerPending() {
        UUID order = sentOrder("proc-1", 41L, NOW.minusSeconds(60), "Lim Wei Jie");
        when(workflow.waiting(anyString(), anyString(), anyLong())).thenReturn(true);

        service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF);

        assertThat(service.pending(ApprovalKind.EAM)).isEmpty();
        assertThat(service.pending(ApprovalKind.CLIENT)).map(ApprovalService.PendingOrder::orderId).hasValue(order);
        assertThat(jdbc.sql("SELECT client_accepted_at IS NULL FROM pif_order").query(Boolean.class).single())
                .as("an EAM approval is not the client's acceptance").isTrue();
    }

    @Test
    void aWorkflowLookupFailureWhileFindingThePendingOrderIsWorkflowUnavailable() {
        sentOrder("proc-1", 41L, NOW.minusSeconds(60), "Lim Wei Jie");
        when(workflow.waiting(anyString(), anyString(), anyLong()))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("down"));

        assertThatThrownBy(() -> service.pending(ApprovalKind.CLIENT)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status().value()).isEqualTo(502);
            assertThat(e.code()).isEqualTo("WORKFLOW_UNAVAILABLE");
        });
    }

    @Test
    void anUnknownOrderIsNotFoundAndAnUnsentOrderCannotBeApproved() {
        assertThatThrownBy(() -> service.approve(ApprovalKind.EAM, UUID.randomUUID(), ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ORDER_NOT_FOUND"));
        UUID order = sentOrder("proc-1", 41L, NOW, "Lim Wei Jie");
        jdbc.sql("UPDATE pif_order SET status = 'SUBMITTED'").update();

        assertThatThrownBy(() -> service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(409);
                    assertThat(e.code()).isEqualTo("ORDER_NOT_SENT");
                });
        assertThat(stored()).isZero();
    }

    @Test
    void aWorkflowNotWaitingAtThatApprovalIsNotPendingAndAWorkflowRefusalIsNotGranted() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Lim Wei Jie");
        when(workflow.prepareDecision(eq("Activity_pifEamApproval"), anyString(), anyLong(), anyMap(), anyString()))
                .thenThrow(refusal(409));
        when(workflow.prepareDecision(eq("Activity_pifClientApproval"), anyString(), anyLong(), anyMap(), anyString()))
                .thenThrow(refusal(403));

        assertThatThrownBy(() -> service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(409);
                    assertThat(e.code()).isEqualTo("NOT_PENDING_APPROVAL");
                });
        assertThatThrownBy(() -> service.approve(ApprovalKind.CLIENT, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(403);
                    assertThat(e.code()).isEqualTo("APPROVAL_NOT_GRANTED");
                });
        assertThat(stored()).isZero();
    }

    @Test
    void anUnreachableWorkflowServiceDuringTheLookupIsABadGatewayNotAServerError() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Lim Wei Jie");
        when(workflow.prepareDecision(anyString(), anyString(), anyLong(), anyMap(), anyString()))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        assertThatThrownBy(() -> service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(502);
                    assertThat(e.code()).isEqualTo("WORKFLOW_UNAVAILABLE");
                });
        assertThat(stored()).isZero();
    }

    @Test
    void approveRefusedAtAuthorizeSavesNothing() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Synthetic Client");
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "TASK_NOT_ASSIGNEE", "This task is assigned to someone else."))
                .when(workflow).authorize(any(), eq(PROOF));

        assertThatThrownBy(() -> service.approve(ApprovalKind.CLIENT, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(stored()).isZero();
        assertThat(jdbc.sql("SELECT client_accepted_at IS NULL FROM pif_order WHERE id = :id")
                .param("id", order).query(Boolean.class).single()).isTrue();
        verify(workflow, never()).deliverDecision(any());
    }

    @Test
    void completionRefusalKeepsTheSavedApprovalPending() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Synthetic Client");
        when(workflow.deliverDecision(any())).thenThrow(org.springframework.web.client.HttpClientErrorException.create(
                HttpStatus.FORBIDDEN, "Forbidden", null,
                "{\"code\":\"COMMAND_NOT_AUTHORIZED\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8), null));

        assertThatThrownBy(() -> service.approve(ApprovalKind.CLIENT, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.code()).isEqualTo("APPROVAL_NOT_GRANTED");
                    assertThat(e.getMessage()).startsWith("The approval is saved.");
                });
        assertThat(stored()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT delivered_at IS NULL FROM pif_workflow_decision").query(Boolean.class).single())
                .isTrue();
    }

    @Test
    void repeatApprovalRedeliversWithoutProof() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Lim Wei Jie");
        when(workflow.deliverDecision(any()))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("timeout"))
                .thenReturn(WorkflowClients.Recorded.COMPLETED);

        assertThatThrownBy(() -> service.approve(ApprovalKind.CLIENT, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(502);
                    assertThat(e.code()).isEqualTo("WORKFLOW_NOT_UPDATED");
                });
        assertThat(stored()).as("one approval, decision and audit").isEqualTo(3);

        ApprovalService later = new ApprovalService(orders, new ApprovalRepository(jdbc),
                new WorkflowDecisionRepository(jdbc, JSON), new OrderAuditRepository(jdbc, JSON), workflow,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                new Binder(new MapConfigurationPropertySource(Map.of())).bindOrCreate("pif", PifProperties.class),
                Clock.fixed(NOW.plusSeconds(300), ZoneOffset.UTC));
        assertThat(later.approve(ApprovalKind.CLIENT, order, "someone.else@uobkh.com", WORKFLOW_ACTOR, null))
                .isEqualTo(new ApprovalService.Approval(order, "client", NOW, ACTOR, "COMPLETED"));
        verify(workflow, times(1)).authorize(any(), eq(PROOF));
        assertThat(jdbc.sql("SELECT delivered_at IS NOT NULL FROM pif_workflow_decision").query(Boolean.class).single())
                .isTrue();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM order_audit_event").query(Integer.class).single())
                .as("no second audit for the repeat").isEqualTo(1);
    }

    @Test
    void repeatingADeliveredApprovalReturnsTheOriginalWithoutAskingTheWorkflowAgain() {
        UUID order = sentOrder("proc-1", 41L, NOW, "Lim Wei Jie");
        service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF);

        assertThat(service.approve(ApprovalKind.EAM, order, ACTOR, WORKFLOW_ACTOR, PROOF))
                .isEqualTo(new ApprovalService.Approval(order, "eam", NOW, ACTOR, "ALREADY_COMPLETED"));
        verify(workflow, times(1)).prepareDecision(anyString(), anyString(), anyLong(), anyMap(), anyString());
        verify(workflow, times(1)).deliverDecision(any());
        assertThat(stored()).as("one approval, decision and audit").isEqualTo(3);
    }

    /** Approvals, decisions and audit events stored, together. */
    private static int stored() {
        return jdbc.sql("SELECT (SELECT COUNT(*) FROM pif_order_approval) + (SELECT COUNT(*) FROM pif_workflow_decision)"
                + " + (SELECT COUNT(*) FROM order_audit_event)").query(Integer.class).single();
    }

    private static org.springframework.web.client.HttpClientErrorException refusal(int status) {
        return org.springframework.web.client.HttpClientErrorException.create(
                org.springframework.http.HttpStatusCode.valueOf(status), "refused", null, null, null);
    }

    private static WorkflowClients.WorkflowDecision decision(String taskKey, String process, long caseId,
                                                              Map<String, Object> variables, String actor) {
        String id = UUID.nameUUIDFromBytes((process + taskKey).getBytes(StandardCharsets.UTF_8)).toString();
        return new WorkflowClients.WorkflowDecision(id, process, caseId, "task-" + id, taskKey, "PIF-CASE-" + caseId,
                7L, variables, actor);
    }

    private String approveAndReadOutcome(ApprovalKind kind, UUID order) {
        try {
            return service.approve(kind, order, ACTOR, WORKFLOW_ACTOR, PROOF).workflow();
        } catch (ApiException rejected) {
            return rejected.code();
        }
    }

    private TaskHandler taskHandler(boolean enabled, String recipient) {
        Outbox outbox = new Outbox(new OutboxRepository(jdbc), JSON, CLOCK);
        return new TaskHandler(orders, new OrderAuditRepository(jdbc, JSON), new HandledTaskRepository(jdbc),
                new WorkflowDecisionRepository(jdbc, JSON), new NotificationSender(new EmailPlanner(properties, recipient),
                outbox, properties), outbox, properties, JSON, CLOCK, new PortalNoticeRepository(jdbc), enabled);
    }

    private TaskResult handle(TaskHandler handler, TaskRequest request) {
        return transactions.execute(status -> handler.handle(request));
    }

    private static TaskRequest approvalRequest(UUID order, String process, long caseId, int version) {
        return new TaskRequest(UUID.randomUUID().toString(), "email-task", TaskHandler.SEND_EAM_APPROVAL_REQUEST,
                process, process, order.toString(), Long.toString(caseId), "PIF-CASE-" + caseId,
                Map.of("pifOrderId", order.toString(), "pifOrderVersion", version), NOW);
    }

    private static List<String> approvalEmails() {
        return jdbc.sql("SELECT payload FROM message_outbox WHERE message_type = 'notification.send.v1' ORDER BY message_id")
                .query(String.class).list();
    }

    private UUID eamOrder(String processInstanceId, long caseId, Instant sentAt, String... clientNames) {
        return sentOrder(processInstanceId, caseId, sentAt, PifOrder.Ownership.EAM, clientNames);
    }

    private UUID sentOrder(String processInstanceId, long caseId, Instant sentAt, String... clientNames) {
        return sentOrder(processInstanceId, caseId, sentAt, PifOrder.Ownership.OWN_TR, clientNames);
    }

    private UUID sentOrder(String processInstanceId, long caseId, Instant sentAt, PifOrder.Ownership ownership,
                           String... clientNames) {
        long email = jdbc.sql("""
                INSERT INTO inbound_email(message_id, mailbox_ref, from_address, subject, received_at,
                                          raw_mime, text_body, outcome, created_at)
                VALUES (:message, 'synthetic-mailbox', 'marcus.tan@example.com', 'Synthetic', :now,
                        :raw, 'Synthetic body', 'ACCEPTED', :now) RETURNING id
                """).param("message", UUID.randomUUID().toString()).param("now", Timestamp.from(NOW))
                .param("raw", new byte[] {1}).query(Long.class).single();
        PifOrder template = OrderTestData.order();
        List<PifOrder.Client> clients = java.util.Arrays.stream(clientNames).map(name -> new PifOrder.Client(
                "1000" + Math.abs(name.hashCode() % 1000), name, "client@example.com", "TR101", true, "USD",
                new BigDecimal("100000"), ownership)).toList();
        UUID id = UUID.randomUUID();
        orders.insert(new PifOrder(id, email, template.trCode(), template.trName(), template.trEmail(),
                PifOrder.Status.AWAITING_VERIFICATION, 1, template.fields(), template.underlyings(), clients,
                template.feeRemarks(), null, null, null, null, null, null, null, null, null, null, NOW, NOW));
        orders.attachCase(id, caseId, "PIF-CASE-" + caseId, processInstanceId, null, NOW);
        orders.markSubmitted(id, 1, ACTOR, Map.of(), NOW);
        orders.markSent(id, sentAt);
        return id;
    }
}
