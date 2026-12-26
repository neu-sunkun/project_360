package com.uobkh.pif.portal;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.EntraActor;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.common.GlobalExceptionHandler;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.order.*;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.workflow.WorkflowClients;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PortalControllerTest {
    PortalAuthentication auth;
    PortalService service;
    MockMvc mvc;
    PortalAuthentication.Actor actor;

    @BeforeEach void setup() {
        auth=mock(PortalAuthentication.class);
        service=mock(PortalService.class);
        actor=new PortalAuthentication.Actor(UUID.randomUUID(),UUID.randomUUID(),"Synthetic TR");
        when(auth.identity(eq("tr"),any(),any())).thenReturn(actor);
        when(service.list(eq(actor),anyString(),eq(0),eq(25)))
                .thenReturn(new PortalService.Page<>(List.of(),0,25,0));
        mvc=MockMvcBuilders.standaloneSetup(new PortalController(auth,service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings={"AWAITING_REVIEW","AWAITING_ACCEPTANCE","RETURNED_FOR_CORRECTION","COMPLETED",
            "RECEIVED","AWAITING_VERIFICATION","SUBMITTED","SENT","RETURNED"})
    void acceptsEveryBusinessViewAndRetainsLegacyFilters(String filter) throws Exception {
        mvc.perform(get("/api/portal/tr/orders").param("status",filter))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        verify(auth).identity(eq("tr"),any(),any());
        verify(service).list(actor,filter,0,25);
    }

    @Test void unknownStatusIsRejectedWithoutReadingOrders() throws Exception {
        mvc.perform(get("/api/portal/tr/orders").param("status","UNKNOWN"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings={"AWAITING_REVIEW","AWAITING_ACCEPTANCE","RETURNED_FOR_CORRECTION","COMPLETED"})
    void businessViewsStillRequireVerifiedPortalIdentity(String filter) throws Exception {
        when(auth.identity(eq("tr"),any(),any())).thenThrow(PortalAuthentication.failure(401,"SIGN_IN_REQUIRED"));
        mvc.perform(get("/api/portal/tr/orders").param("status",filter))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_IN_REQUIRED"));
        verifyNoInteractions(service);
    }

    @Test void submitRefusedAtAuthorizeSavesNothing() throws Exception {
        var order = OrderTestData.order();
        var fixture = new SubmitFixture(order);
        var decision = fixture.decision;
        when(fixture.workflow.prepareDecision(eq("verifyOrder"), eq(order.processInstanceId()), eq(order.caseId()),
                anyMap(), eq(decision.actor()))).thenReturn(decision);
        String proof = "Bearer synthetic.proof.token";
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "TASK_NOT_ASSIGNEE", "This task is assigned to someone else."))
                .when(fixture.workflow).authorize(decision, proof);

        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")
                        .header(GatewayAuthentication.USER_PROOF, proof))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_ASSIGNEE"));
        verify(fixture.workflow).authorize(decision, proof);
        fixture.assertNothingSaved(order);
    }

    @Test void submitWithoutProofIsRefused() throws Exception {
        var order = OrderTestData.order();
        var fixture = new SubmitFixture(order);
        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("USER_PROOF_REQUIRED"));
        fixture.assertNothingSaved(order);
    }

    @Test void retryOfSubmittedOrderNeedsNoProof() throws Exception {
        var order = mock(PifOrder.class);
        UUID id = UUID.randomUUID();
        when(order.id()).thenReturn(id);
        when(order.caseId()).thenReturn(42L);
        when(order.status()).thenReturn(PifOrder.Status.SUBMITTED);
        when(order.submittedVersion()).thenReturn(1);
        var fixture = new SubmitFixture(order);
        var decision = fixture.decision;
        var saved = new WorkflowDecisionRepository.SavedDecision(UUID.fromString(decision.commandId()), id, "SUBMIT",
                1, null, decision.actor(), decision.processInstanceId(), decision.caseId(), decision.taskId(),
                decision.taskKey(), decision.caseNumber(), decision.revision(), decision.variables(), null);
        when(fixture.decisions.findFor(id, "SUBMIT")).thenReturn(Optional.of(saved));
        when(fixture.workflow.deliverDecision(decision)).thenReturn(WorkflowClients.Recorded.COMPLETED);

        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isOk());
        verify(fixture.workflow).deliverDecision(decision);
        verifyNoMoreInteractions(fixture.workflow);
        verify(fixture.decisions).markDelivered(eq(saved.commandId()), any());
        verifyNoInteractions(fixture.transactions, fixture.audit, fixture.notifications);
    }

    @Test void blockedSubmitNeverRequestsWorkflowAuthorization() throws Exception {
        var order = OrderTestData.order();
        var fields = new java.util.HashMap<>(order.fields());
        fields.remove("issuer");
        var blocked = order.withContent(fields, order.underlyings(), order.clients(), order.feeRemarks());
        var fixture = new SubmitFixture(blocked);

        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", blocked.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")
                        .header(GatewayAuthentication.USER_PROOF, "Bearer synthetic.proof.token"))
                .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("ORDER_HAS_BLOCKING_CHECKS"));
        verifyNoInteractions(fixture.workflow, fixture.notifications);
        fixture.assertNothingSaved(blocked);
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 409})
    void taskLookupWithoutAnErrorCodeReturnsConflict(int upstreamStatus) throws Exception {
        var order = OrderTestData.order();
        var fixture = new SubmitFixture(order);
        when(fixture.workflow.prepareDecision(eq("verifyOrder"), eq(order.processInstanceId()), eq(order.caseId()),
                anyMap(), eq(fixture.decision.actor()))).thenThrow(HttpClientErrorException.create(
                        HttpStatus.valueOf(upstreamStatus), "Not pending", null, new byte[0], null));

        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")
                        .header(GatewayAuthentication.USER_PROOF, "Bearer synthetic.proof.token"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_PENDING"));
        verify(fixture.workflow, never()).authorize(any(), any());
        fixture.assertNothingSaved(order);
    }

    @Test void preCutoverDecisionRefusalStillReportsThatTheDecisionIsSaved() throws Exception {
        var order = OrderTestData.order();
        var fixture = new SubmitFixture(order);
        var decision = fixture.decision;
        var saved = new WorkflowDecisionRepository.SavedDecision(UUID.fromString(decision.commandId()), order.id(), "CORRECT",
                1, null, decision.actor(), decision.processInstanceId(), decision.caseId(), decision.taskId(),
                decision.taskKey(), decision.caseNumber(), decision.revision(), decision.variables(), null);
        when(fixture.decisions.findFor(order.id(), "CORRECT")).thenReturn(Optional.of(saved));
        when(fixture.workflow.deliverDecision(decision)).thenThrow(HttpClientErrorException.create(
                HttpStatus.FORBIDDEN, "Forbidden", null,
                "{\"code\":\"COMMAND_NOT_AUTHORIZED\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8), null));

        fixture.http.perform(post("/api/portal/tr/orders/{id}/submit", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REVIEWER_NOT_ALLOWED"))
                .andExpect(jsonPath("$.message").value("The decision is saved but the workflow does not accept this reviewer"));
        verify(fixture.workflow).deliverDecision(decision);
        verifyNoMoreInteractions(fixture.workflow);
        verify(fixture.decisions, never()).markDelivered(any(), any());
    }

    private final class SubmitFixture {
        final OrderRepository orders = mock(OrderRepository.class);
        final WorkflowDecisionRepository decisions = mock(WorkflowDecisionRepository.class);
        final OrderAuditRepository audit = mock(OrderAuditRepository.class);
        final WorkflowClients workflow = mock(WorkflowClients.class);
        final TransactionTemplate transactions = mock(TransactionTemplate.class);
        final NotificationClient notifications = mock(NotificationClient.class);
        final WorkflowClients.WorkflowDecision decision;
        final MockMvc http;

        SubmitFixture(PifOrder order) {
            UUID id = order.id();
            when(notifications.latestVersion(anyString())).thenReturn(1);
            var properties = new org.springframework.boot.context.properties.bind.Binder(
                    new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(Map.of()))
                    .bindOrCreate("pif", com.uobkh.pif.config.PifProperties.class);
            var orderService = spy(new OrderService(orders, decisions, audit, mock(InboundEmailRepository.class),
                    new OrderValidation(properties), mock(OrderEditor.class), mock(EmailPreviewer.class),
                    notifications, workflow, transactions, properties, Clock.systemUTC()));
            var detail = mock(OrderDtos.OrderDetail.class);
            when(detail.id()).thenReturn(id);
            doReturn(detail).when(orderService).detail(id);
            when(orders.find(id)).thenReturn(Optional.of(order));
            var access = mock(PortalAccessRepository.class);
            when(access.scope(actor.tenant(), actor.object(), "tr")).thenReturn(Optional.of("TR101"));
            when(access.ownsOrder(id, "TR101")).thenReturn(true);
            when(access.orderState(id)).thenReturn(
                    new PortalAccessRepository.OrderState(id, "PIF-2026-12-0001", "AWAITING_ACCEPTANCE"));
            var portal = new PortalService(access, mock(PortalNoticeRepository.class), orderService,
                    orders, audit, Clock.systemUTC());
            ReflectionTestUtils.setField(portal, "workflowCommandsEnabled", true);
            http = MockMvcBuilders.standaloneSetup(new PortalController(auth, portal))
                    .setControllerAdvice(new GlobalExceptionHandler()).build();
            decision = new WorkflowClients.WorkflowDecision(UUID.randomUUID().toString(), order.processInstanceId(),
                    order.caseId(), "task-1", "verifyOrder", order.caseNumber(), 1, Map.of("pifDecision", "SUBMIT"),
                    EntraActor.of(actor.tenant().toString(), actor.object().toString()));
        }

        void assertNothingSaved(PifOrder order) {
            verify(orders).find(order.id());
            verifyNoMoreInteractions(orders);
            verify(decisions).findFor(order.id(), "CORRECT");
            verifyNoMoreInteractions(decisions);
            verifyNoInteractions(transactions, audit);
            assertThat(order.status()).isEqualTo(PifOrder.Status.AWAITING_VERIFICATION);
        }
    }
}
