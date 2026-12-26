package com.uobkh.pif.order;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.common.GlobalExceptionHandler;
import com.uobkh.pif.workflow.WorkflowClients;
import java.time.Clock;
import java.util.Map;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The dev-only approval test API: its exact JSON contract, the superadmin gate and the dev flag. */
class ApprovalTestControllerTest {
    private static final UUID ORDER = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final String ACTOR = "tester@uobkh.com";
    private static final String WORKFLOW_ACTOR = "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String PROOF = "Bearer synthetic.proof.token";
    private static final Instant SENT = Instant.parse("2026-11-26T07:00:00Z");
    private static final Instant APPROVED = Instant.parse("2026-11-26T08:00:00Z");

    private final ApprovalService service = mock(ApprovalService.class);

    private MockMvc http(boolean enabled) {
        return http(enabled, service);
    }

    private MockMvc http(boolean enabled, ApprovalService approvalService) {
        return MockMvcBuilders.standaloneSetup(new ApprovalTestController(approvalService,
                        new BedrockTestProperties(true, List.of("superadmin"), "tr.test@example.com", null), enabled))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String... roles) {
        return request.requestAttr(GatewayAuthentication.ROLES, List.of(roles))
                .requestAttr(GatewayAuthentication.ACTOR, ACTOR)
                .requestAttr("pif.workflowActor", WORKFLOW_ACTOR);
    }

    @Test
    void withTheFlagOffBothRoutesAreNotFound() throws Exception {
        http(false).perform(as(get("/api/pif-test/approvals/eam/pending"), "superadmin"))
                .andExpect(status().isNotFound());
        http(false).perform(as(post("/api/pif-test/approvals/client/{id}/approve", ORDER), "superadmin"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(service);
    }

    @Test
    void onlySuperadminMayUseIt() throws Exception {
        http(true).perform(as(get("/api/pif-test/approvals/eam/pending"), "ta"))
                .andExpect(status().isForbidden());
        http(true).perform(as(post("/api/pif-test/approvals/eam/{id}/approve", ORDER), "pif-ops"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void anUnknownKindIsABadRequest() throws Exception {
        http(true).perform(as(get("/api/pif-test/approvals/tr/pending"), "superadmin"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_APPROVAL_KIND"));
        http(true).perform(as(post("/api/pif-test/approvals/EAM/{id}/approve", ORDER), "superadmin"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_APPROVAL_KIND"));
        verifyNoInteractions(service);
    }

    @Test
    void nothingPendingIsANullPending() throws Exception {
        when(service.pending(ApprovalKind.EAM)).thenReturn(Optional.empty());

        http(true).perform(as(get("/api/pif-test/approvals/eam/pending"), "superadmin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("eam"))
                .andExpect(jsonPath("$.pending").isEmpty())
                .andExpect(jsonPath("$.pending").hasJsonPath());
    }

    @Test
    void thePendingOrderIsDescribedForTheTestPage() throws Exception {
        when(service.pending(ApprovalKind.CLIENT)).thenReturn(Optional.of(new ApprovalService.PendingOrder(ORDER,
                "PIF-2026-11-0007", "PIF-000123", "A, B", SENT, 3)));

        http(true).perform(as(get("/api/pif-test/approvals/client/pending"), "superadmin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("client"))
                .andExpect(jsonPath("$.pending.orderId").value(ORDER.toString()))
                .andExpect(jsonPath("$.pending.reference").value("PIF-2026-11-0007"))
                .andExpect(jsonPath("$.pending.caseNumber").value("PIF-000123"))
                .andExpect(jsonPath("$.pending.clientNames").value("A, B"))
                .andExpect(jsonPath("$.pending.sentAt").value("2026-11-26T07:00:00Z"))
                .andExpect(jsonPath("$.pending.version").value(3));
    }

    @Test
    void approvingCompletesTheTaskAsTheCallerAndAnswersTheApproval() throws Exception {
        when(service.approve(ApprovalKind.CLIENT, ORDER, ACTOR, WORKFLOW_ACTOR, null))
                .thenReturn(new ApprovalService.Approval(ORDER, "client", APPROVED, ACTOR, "COMPLETED"));

        http(true).perform(as(post("/api/pif-test/approvals/client/{id}/approve", ORDER), "superadmin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(ORDER.toString()))
                .andExpect(jsonPath("$.kind").value("client"))
                .andExpect(jsonPath("$.approvedAt").value("2026-11-26T08:00:00Z"))
                .andExpect(jsonPath("$.approvedBy").value(ACTOR))
                .andExpect(jsonPath("$.workflow").value("COMPLETED"));
        verify(service).approve(ApprovalKind.CLIENT, ORDER, ACTOR, WORKFLOW_ACTOR, null);
    }

    @Test
    void theServicesRefusalsKeepTheirStatusAndCode() throws Exception {
        for (ApiException refusal : List.of(
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"),
                new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_SENT", "not sent"),
                new ApiException(HttpStatus.CONFLICT, "NOT_PENDING_APPROVAL", "not waiting"),
                new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_NOT_GRANTED", "refused"),
                new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_NOT_UPDATED", "saved, not delivered"),
                new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_UNAVAILABLE", "lookup failed"))) {
            doThrow(refusal).when(service).approve(ApprovalKind.EAM, ORDER, ACTOR, WORKFLOW_ACTOR, null);
            http(true).perform(as(post("/api/pif-test/approvals/eam/{id}/approve", ORDER), "superadmin"))
                    .andExpect(status().is(refusal.status().value()))
                    .andExpect(jsonPath("$.code").value(refusal.code()));
        }
    }

    @Test
    void approveForwardsUserProof() throws Exception {
        var workflow = mock(WorkflowClients.class);
        var orders = mock(OrderRepository.class);
        var order = mock(PifOrder.class);
        when(order.status()).thenReturn(PifOrder.Status.SENT);
        when(order.caseId()).thenReturn(41L);
        when(order.processInstanceId()).thenReturn("proc-1");
        when(orders.find(ORDER)).thenReturn(Optional.of(order));
        var settings = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("pif", com.uobkh.pif.config.PifProperties.class);
        var decision = new WorkflowClients.WorkflowDecision("command-1", "proc-1", 41L, "task-1",
                settings.workflow().clientApprovalTaskKey(), "PIF-1", 1, ApprovalService.APPROVED, WORKFLOW_ACTOR);
        when(workflow.prepareDecision(decision.taskKey(), "proc-1", 41L, ApprovalService.APPROVED, WORKFLOW_ACTOR))
                .thenReturn(decision);
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "TASK_NOT_ASSIGNEE", "Assigned to someone else."))
                .when(workflow).authorize(decision, PROOF);
        var approvalService = new ApprovalService(orders, mock(ApprovalRepository.class),
                mock(WorkflowDecisionRepository.class), mock(OrderAuditRepository.class), workflow,
                mock(TransactionTemplate.class), settings, Clock.systemUTC());

        http(true, approvalService).perform(as(post("/api/pif-test/approvals/client/{id}/approve", ORDER), "superadmin")
                        .header(GatewayAuthentication.USER_PROOF, PROOF))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_ASSIGNEE"));
        verify(workflow).authorize(argThat(command -> WORKFLOW_ACTOR.equals(command.actor())), eq(PROOF));
    }

    @Test
    void approvingNeedsAVerifiedWorkflowIdentity() throws Exception {
        http(true).perform(post("/api/pif-test/approvals/eam/{id}/approve", ORDER)
                        .requestAttr(GatewayAuthentication.ROLES, List.of("superadmin"))
                        .requestAttr(GatewayAuthentication.ACTOR, ACTOR))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKFLOW_IDENTITY_REQUIRED"));
        verifyNoInteractions(service);
    }
}
