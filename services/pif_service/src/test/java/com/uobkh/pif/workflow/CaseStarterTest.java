package com.uobkh.pif.workflow;

import com.uobkh.pif.intake.EntraSenderCheck;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.sending.EmailPlanner;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;

class CaseStarterTest {
    private static final String SENDER = "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String OVERRIDE = "entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final UUID ORDER = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

    @Test
    void anUnresolvedSenderOwnerIsShownOnTheOrderWithoutCallingCaseApi() {
        OrderRepository orders = mock(OrderRepository.class);
        OrderAuditRepository audit = mock(OrderAuditRepository.class);
        WorkflowClients clients = mock(WorkflowClients.class);
        EntraSenderCheck directory = mock(EntraSenderCheck.class);
        PifOrder order = mock(PifOrder.class);
        when(order.id()).thenReturn(ORDER);
        when(order.processInstanceId()).thenReturn(null);
        when(order.trCode()).thenReturn(null);
        when(orders.find(ORDER)).thenReturn(Optional.of(order));
        Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

        PifOrder returned = new CaseStarter(orders, audit, clients, clock, directory,
                new EmailPlanner(OrderTestData.properties()), false, "").startFromMailbox(ORDER);

        assertThat(returned).isSameAs(order);
        verify(orders).recordCaseError(ORDER, CaseStarter.UNRESOLVED_SENDER_OWNER, Instant.EPOCH);
        verifyNoInteractions(clients, audit);
    }

    @Test
    void devTestingCanOpenTheCaseOfAnOrderWhoseSenderOwnerIsUnresolved() {
        OrderRepository orders = mock(OrderRepository.class);
        OrderAuditRepository audit = mock(OrderAuditRepository.class);
        WorkflowClients clients = mock(WorkflowClients.class);
        PifOrder order = mock(PifOrder.class);
        when(order.id()).thenReturn(ORDER);
        when(order.processInstanceId()).thenReturn(null);
        when(order.trCode()).thenReturn(null);
        when(order.trEmail()).thenReturn("tester@uobkh.test");
        when(orders.find(ORDER)).thenReturn(Optional.of(order));
        when(clients.createIntakeCase(eq(ORDER), eq("tester@uobkh.test"), isNull(), any(), eq("")))
                .thenReturn(new WorkflowClients.StartedCase(42, "PIF-0042", "proc-1", null));
        Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

        new CaseStarter(orders, audit, clients, clock, mock(EntraSenderCheck.class),
                new EmailPlanner(OrderTestData.properties()), true, "").startFromMailbox(ORDER);

        verify(orders).attachCase(ORDER, 42, "PIF-0042", "proc-1", null, Instant.EPOCH);
        verify(orders, never()).recordCaseError(any(), any(), any());
    }

    @Test
    void theVerifiedSenderIsTheApprover() {
        assertThat(mailboxCasePayload("", List.of()).get("verifier")).isEqualTo(SENDER);
    }

    @Test
    void devTestingAssignsEveryCaseToTheConfiguredApproverWhileKeepingTheSender() {
        Map<String, Object> payload = mailboxCasePayload("aaronsohyh@uobkayhian.com", List.of());

        assertThat(payload.get("verifier")).isEqualTo(OVERRIDE);
        assertThat(payload.get("trEmail")).isEqualTo("marcus.tan@uobkh.test");
    }

    @Test
    void theCaseNotificationUsesTheStoredSenderAndName() {
        assertThat(mailboxCasePayload("", "", "Marcus Tan", List.of()))
                .containsEntry("pifNotificationTo", "marcus.tan@uobkh.test")
                .containsEntry("pifNotificationRecipientName", "Marcus Tan");
    }

    @Test
    void testDeliveryRedirectsTheCaseNotificationWithoutChangingTheSenderOrApprover() {
        assertThat(mailboxCasePayload("", "reviewer@example.com", "Marcus Tan", List.of()))
                .containsEntry("pifNotificationTo", "reviewer@example.com")
                .containsEntry("pifNotificationRecipientName", "Marcus Tan")
                .containsEntry("trEmail", "marcus.tan@uobkh.test")
                .containsEntry("verifier", SENDER);
    }

    @Test
    void theCaseNotificationUsesTheSenderAddressAsTheNameWhenTheNameIsMissing() {
        assertThat(mailboxCasePayload("", "", "", List.of()))
                .containsEntry("pifNotificationRecipientName", "marcus.tan@uobkh.test");
    }

    @Test
    void sendsABooleanTrueForAnOrderWithOnlyConfirmedEamClients() {
        var eam = client("1000001", "E200", PifOrder.Ownership.EAM);
        var sendersEamAccount = client("1000002", "E201", PifOrder.Ownership.OWN_TR);

        assertThat(mailboxCasePayload("", List.of(eam, sendersEamAccount))).containsEntry("isEAM", true);
    }

    @Test
    void sendsABooleanFalseForTrMixedOrUnclassifiedOrders() {
        var eam = client("1000001", "E200", PifOrder.Ownership.EAM);
        var tr = client("1000002", "TR101", PifOrder.Ownership.OWN_TR);
        var legacy = client("1000003", "E300", null);

        assertThat(mailboxCasePayload("", List.of(tr))).containsEntry("isEAM", false);
        assertThat(mailboxCasePayload("", List.of(eam, tr))).containsEntry("isEAM", false);
        assertThat(mailboxCasePayload("", List.of(eam, legacy))).containsEntry("isEAM", false);
        assertThat(mailboxCasePayload("", List.of())).containsEntry("isEAM", false);
    }

    private static PifOrder.Client client(String account, String dealer, PifOrder.Ownership ownership) {
        return new PifOrder.Client(account, null, null, dealer, false, null, null, ownership);
    }

    private static Map<String, Object> mailboxCasePayload(String verifierOverride, List<PifOrder.Client> orderClients) {
        return mailboxCasePayload(verifierOverride, "", "Marcus Tan", orderClients);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mailboxCasePayload(String verifierOverride, String recipientOverride,
                                                          String senderName, List<PifOrder.Client> orderClients) {
        OrderRepository orders = mock(OrderRepository.class);
        WorkflowClients clients = mock(WorkflowClients.class);
        PifOrder order = mock(PifOrder.class);
        when(order.id()).thenReturn(ORDER);
        when(order.trCode()).thenReturn("TR101");
        when(order.trEmail()).thenReturn("marcus.tan@uobkh.test");
        when(order.trName()).thenReturn(senderName);
        when(order.clients()).thenReturn(orderClients);
        when(orders.find(ORDER)).thenReturn(Optional.of(order));
        when(clients.createIntakeCase(any(), any(), any(), any(), any()))
                .thenReturn(new WorkflowClients.StartedCase(42, "PIF-0042", "proc-1", null));

        var directory = mock(EntraSenderCheck.class);
        when(directory.workflowVerifier("marcus.tan@uobkh.test")).thenReturn(SENDER);
        when(directory.workflowVerifier("aaronsohyh@uobkayhian.com")).thenReturn(OVERRIDE);
        new CaseStarter(orders, mock(OrderAuditRepository.class), clients, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                directory, new EmailPlanner(OrderTestData.properties(), recipientOverride), false, verifierOverride)
                .startFromMailbox(ORDER);

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(clients).createIntakeCase(eq(ORDER), any(), any(), payload.capture(), any());
        return payload.getValue();
    }
}
