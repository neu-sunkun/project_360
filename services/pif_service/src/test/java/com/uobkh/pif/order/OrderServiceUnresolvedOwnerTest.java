package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.workflow.WorkflowClients;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Submit rejects an Entra-only draft before template, workflow, or durable-decision side effects. */
class OrderServiceUnresolvedOwnerTest {
    @Test
    void unresolvedOwnerSubmitIsBlockedBeforeAnyDownstreamEffect() {
        var orders = mock(OrderRepository.class);
        var decisions = mock(WorkflowDecisionRepository.class);
        var audit = mock(OrderAuditRepository.class);
        var emails = mock(InboundEmailRepository.class);
        var editor = mock(OrderEditor.class);
        var previewer = mock(EmailPreviewer.class);
        var notifications = mock(NotificationClient.class);
        var workflow = mock(WorkflowClients.class);
        var transactions = mock(TransactionTemplate.class);
        var order = unresolvedOrder();
        when(orders.find(order.id())).thenReturn(Optional.of(order));

        var service = new OrderService(orders, decisions, audit, emails,
                new OrderValidation(OrderTestData.properties()), editor, previewer, notifications, workflow,
                transactions, OrderTestData.properties(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        assertThatThrownBy(() -> service.submitAs(order.id(), order.version(), java.util.Map.of(), "tester@uobkh.com", null, null))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    org.assertj.core.api.Assertions.assertThat(error.code()).isEqualTo("ORDER_HAS_BLOCKING_CHECKS");
                    org.assertj.core.api.Assertions.assertThat(error.status().value()).isEqualTo(422);
                });

        verify(decisions).findFor(order.id(), "CORRECT");
        verify(orders, never()).lock(any());
        verify(orders, never()).markSubmitted(any(), any(Integer.class), any(), any(), any());
        verifyNoInteractions(audit, emails, editor, previewer, notifications, workflow, transactions);
    }

    private static PifOrder unresolvedOrder() {
        PifOrder complete = OrderTestData.order();
        return new PifOrder(complete.id(), complete.inboundEmailId(), null, complete.trName(), complete.trEmail(),
                complete.status(), complete.version(), complete.fields(), complete.underlyings(), complete.clients(),
                complete.feeRemarks(), complete.caseId(), complete.caseNumber(), complete.processInstanceId(),
                complete.caseError(), complete.submittedVersion(), complete.submittedBy(), complete.submittedAt(),
                complete.templateVersions(), complete.returnNote(), complete.sentAt(), complete.createdAt(),
                complete.updatedAt());
    }
}
