package com.uobkh.pif.sending;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.messaging.Outbox;
import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.PifOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewTestRecipientTest {
    private static final String RECIPIENT = "reviewer@example.com";
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(PifProperties.class, OrderTestData::properties).withBean(EmailPlanner.class);

    @Test
    void everyQueuedEmailUsesOnlyTheTestRecipientIncludingDeskAndReturn() {
        context.withPropertyValues("pif.test.recipient-override=" + RECIPIENT).run(started -> {
            EmailPlanner planner = started.getBean(EmailPlanner.class);
            var original = OrderTestData.order();
            var order = original.withContent(original.fields(), original.underlyings(),
                    List.of(original.clients().getFirst(), new PifOrder.Client("1000456", "EAM Client",
                            "eam-client@example.com", "E200", true, "USD", java.math.BigDecimal.TEN,
                            PifOrder.Ownership.EAM)), original.feeRemarks());
            assertThat(planner.orderEmails(order)).hasSize(3).allSatisfy(plan -> {
                assertThat(plan.to()).extracting(EmailPlanner.Address::email).containsExactly(RECIPIENT);
                assertThat(plan.cc()).isEmpty();
                assertThat(plan.groups()).isEmpty();
            });
            assertThat(planner.returnEmail(order, "Please correct").to())
                    .extracting(EmailPlanner.Address::email).containsExactly(RECIPIENT);

            Outbox outbox = mock(Outbox.class);
            PifProperties properties = mock(PifProperties.class);
            PifProperties.Messaging messaging = mock(PifProperties.Messaging.class);
            when(properties.messaging()).thenReturn(messaging);
            when(messaging.notificationExchange()).thenReturn("notification");
            when(messaging.notificationRoutingKey()).thenReturn("notification.send.v1");
            var sender = new NotificationSender(planner, outbox, properties);
            assertThat(sender.sendOrder(order, "test-send")).isEqualTo(3);
            sender.sendReturn(order, "Please correct", "test-return");

            ArgumentCaptor<Object> commands = ArgumentCaptor.forClass(Object.class);
            verify(outbox, times(4)).enqueue(eq("notification"), eq("notification.send.v1"),
                    eq("notification.send.v1"), anyString(), commands.capture());
            assertThat(commands.getAllValues()).allSatisfy(value -> {
                Map<?, ?> command = (Map<?, ?>) value;
                Map<?, ?> recipients = (Map<?, ?>) command.get("recipients");
                assertThat(recipients.keySet()).isEqualTo(java.util.Set.of("to"));
                List<?> to = (List<?>) recipients.get("to");
                assertThat(to).singleElement().satisfies(address ->
                        assertThat(((Map<?, ?>) address).get("email")).isEqualTo(RECIPIENT));
                assertThat(((Map<?, ?>) command.get("data")).get("trEmail")).isEqualTo(order.trEmail());
            });
        });
    }

    @Test
    void previewShowsTheSameTestDestinationWithoutResolvingOriginalGroups() {
        context.withPropertyValues("pif.test.recipient-override=" + RECIPIENT).run(started -> {
            NotificationClient notifications = mock(NotificationClient.class);
            when(notifications.latestVersion(anyString())).thenReturn(1);
            for (String template : List.of("pif.client-confirmation", "pif.order-desk")) {
                when(notifications.template(template, 1)).thenReturn(
                        new NotificationClient.TemplateVersion(template, 1, "PIF {{product}}", "{{trName}}", null));
            }
            var preview = new EmailPreviewer(started.getBean(EmailPlanner.class), notifications)
                    .preview(OrderTestData.order());
            assertThat(preview.problems()).isEmpty();
            assertThat(preview.emails()).hasSize(2).allSatisfy(email -> {
                assertThat(email.to()).extracting(EmailPlanner.Address::email).containsExactly(RECIPIENT);
                assertThat(email.cc()).isEmpty();
            });
            verify(notifications, never()).groupMembers(anyString());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"broken", "one@example.com,two@example.com", "Name <one@example.com>",
            "one@example.com\r\nBcc: two@example.com"})
    void invalidOverrideFailsStartupInsteadOfFallingBackToRealRecipients(String invalid) {
        context.withPropertyValues("pif.test.recipient-override=" + invalid)
                .run(started -> assertThat(started).hasFailed());
    }
}
