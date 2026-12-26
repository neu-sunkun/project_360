package com.uobkh.pif.intake;

import com.uobkh.pif.extraction.OrderExtractor;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.register.Register;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The Mailpit poller's intake: an order, and so a case with the sender as approver, only for a sender Entra knows. */
class IntakeRecorderTest {
    private static final String SENDER = "marcus.tan@uobkh.test";
    private static final InboundEmail EMAIL = new InboundEmail("<id@test>", SENDER, List.of("orders@uobkh.test"),
            "Order", Instant.EPOCH, "body", List.of(),
            ("From: " + SENDER + "\r\nTo: orders@uobkh.test\r\nSubject: Order\r\n\r\nbody\r\n")
                    .getBytes(StandardCharsets.UTF_8));

    @Test
    void aRegisteredSenderEntraCannotFindIsSetAsideWithoutAnOrder() {
        InboundEmailRepository emails = mock(InboundEmailRepository.class);
        OrderRepository orders = mock(OrderRepository.class);
        OrderExtractor extractor = mock(OrderExtractor.class);
        SenderCheck senderCheck = mock(SenderCheck.class);
        when(senderCheck.check(EMAIL)).thenReturn(new SenderCheck.Accepted(
                new Register.TradingRepresentative("TR101", "Marcus Tan", SENDER)));
        EntraSenderCheck entra = mock(EntraSenderCheck.class);
        when(entra.check(SENDER)).thenReturn(Optional.of(new SenderCheck.Rejected("SENDER_NOT_IN_DIRECTORY",
                "The sender was not found in the Entra directory")));

        Optional<java.util.UUID> order = new IntakeRecorder(emails, orders, mock(OrderAuditRepository.class),
                senderCheck, entra, extractor, mock(Register.class), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
                .record(EMAIL, "mailpit-1");

        assertThat(order).isEmpty();
        verify(emails).insert(eq(EMAIL), eq("mailpit-1"), eq("REJECTED"), eq("SENDER_NOT_IN_DIRECTORY"), anyString(),
                any());
        verifyNoInteractions(orders, extractor);
    }
}
