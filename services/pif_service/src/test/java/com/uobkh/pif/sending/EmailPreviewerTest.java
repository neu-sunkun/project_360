package com.uobkh.pif.sending;

import com.uobkh.pif.order.OrderTestData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmailPreviewerTest {
    private final NotificationClient notifications = mock(NotificationClient.class);
    private final EmailPreviewer previewer = new EmailPreviewer(new EmailPlanner(OrderTestData.properties()),
            notifications);

    @Test
    void rendersTheClientPifAndTheDeskEmailWithTheCurrentTemplates() {
        template("pif.client-confirmation", 3, "PIF {{product}} {{clientCurrency}} {{clientAmount}}",
                "Dear {{recipient.name}},\n{{#underlyings}}{{ticker}} {{spot}}\n{{/underlyings}}");
        template("pif.order-desk", 2, "Order {{product}}", "{{side}} {{reofferPrice}} {{feeRemarks}}");
        when(notifications.groupMembers("pif.products-desk"))
                .thenReturn(List.of(new NotificationClient.Address("desk@example.com", "Products Desk")));

        EmailPreviewer.Preview preview = previewer.preview(OrderTestData.order());

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.templateVersions()).containsEntry("pif.client-confirmation", 3)
                .containsEntry("pif.order-desk", 2);
        assertThat(preview.emails()).hasSize(2);
        EmailPreviewer.RenderedEmail client = preview.emails().getFirst();
        assertThat(client.kind()).isEqualTo(EmailPlanner.Kind.CLIENT_PIF);
        assertThat(client.accountNumber()).isEqualTo("1000123");
        assertThat(client.to()).containsExactly(new EmailPlanner.Address("lim.weijie@example.com", "Lim Wei Jie"));
        assertThat(client.cc()).containsExactly(new EmailPlanner.Address("marcus.tan@example.com", "Marcus Tan"));
        assertThat(client.subject()).isEqualTo("PIF FCN USD 150000");
        assertThat(client.textBody()).isEqualTo("Dear Lim Wei Jie,\nFUTU US 142.30\n");
        EmailPreviewer.RenderedEmail desk = preview.emails().get(1);
        assertThat(desk.to()).containsExactly(new EmailPlanner.Address("desk@example.com", "Products Desk"));
        assertThat(desk.textBody()).isEqualTo("Buy 99.5% 50bps upfront");
    }

    @Test
    void aClientTemplateThatNamesAnInternalValueFailsInsteadOfLeakingIt() {
        template("pif.client-confirmation", 1, "PIF", "Reoffer {{reofferPrice}}, fees {{feeRemarks}}");
        template("pif.order-desk", 1, "Order", "ok");
        when(notifications.groupMembers("pif.products-desk"))
                .thenReturn(List.of(new NotificationClient.Address("desk@example.com", null)));

        EmailPreviewer.Preview preview = previewer.preview(OrderTestData.order());

        assertThat(preview.emails()).extracting(EmailPreviewer.RenderedEmail::kind)
                .containsExactly(EmailPlanner.Kind.PRODUCTS_DESK);
        assertThat(preview.problems()).singleElement().satisfies(problem -> {
            assertThat(problem.kind()).isEqualTo(EmailPlanner.Kind.CLIENT_PIF);
            assertThat(problem.message()).contains("reofferPrice");
        });
    }

    @Test
    void aMissingTemplateIsAProblem() {
        when(notifications.latestVersion(anyString())).thenReturn(0);

        EmailPreviewer.Preview preview = previewer.preview(OrderTestData.order());

        assertThat(preview.emails()).isEmpty();
        assertThat(preview.problems()).hasSize(2);
    }

    private void template(String key, int version, String subject, String text) {
        when(notifications.latestVersion(key)).thenReturn(version);
        when(notifications.template(key, version))
                .thenReturn(new NotificationClient.TemplateVersion(key, version, subject, text, null));
    }

}
