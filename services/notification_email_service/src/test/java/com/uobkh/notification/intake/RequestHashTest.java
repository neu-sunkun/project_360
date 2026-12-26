package com.uobkh.notification.intake;

import com.uobkh.notification.intake.NotificationDtos.Correlation;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import com.uobkh.notification.intake.NotificationDtos.Recipients;
import com.uobkh.notification.intake.NotificationDtos.TemplateRef;
import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestHashTest {
    private static final List<Recipient> CLIENT = List.of(new Recipient("client@example.com", "Client"));

    /**
     * Changing this form changes every hash, so retries of commands already in flight would be rejected as
     * conflicts. Only change it together with a new contract version.
     */
    @Test
    void canonicalFormIsPinned() {
        String expected = "{\"correlation\":{\"source\":\"test\"},\"data\":{\"quantity\":1000},"
                + "\"notificationId\":\"n-1\",\"recipients\":{\"to\":[{\"email\":\"client@example.com\","
                + "\"name\":\"Client\"}]},\"template\":{\"key\":\"pif.client-trade-notice\",\"version\":1}}";
        NotificationCommand command = command(new Recipients(CLIENT, List.of()), Map.of("quantity", 1000));

        assertThat(RequestHash.canonicalJson(command)).isEqualTo(expected);
        assertThat(RequestHash.of(command)).isEqualTo(RequestHash.sha256(expected));
    }

    @Test
    void unusedOptionalFieldsDoNotChangeTheHash() {
        NotificationCommand withoutCopies = command(new Recipients(CLIENT, null), Map.of("quantity", 1000));
        NotificationCommand withEmptyCopies = command(new Recipients(CLIENT, List.of(), List.of(), List.of()),
                Map.of("quantity", 1000));
        NotificationCommand withCopy = command(new Recipients(CLIENT, List.of(),
                List.of(new Recipient("tr@example.com", "TR")), List.of()), Map.of("quantity", 1000));

        assertThat(RequestHash.of(withEmptyCopies)).isEqualTo(RequestHash.of(withoutCopies));
        assertThat(RequestHash.of(withCopy)).isNotEqualTo(RequestHash.of(withoutCopies));
    }

    @Test
    void mapKeyOrderDoesNotChangeTheHash() {
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("instrument", "AAPL");
        first.put("quantity", 1000);
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("quantity", 1000);
        second.put("instrument", "AAPL");

        assertThat(RequestHash.of(command(first))).isEqualTo(RequestHash.of(command(second)));
    }

    @Test
    void differentContentChangesTheHash() {
        assertThat(RequestHash.of(command(Map.of("quantity", 1000))))
                .isNotEqualTo(RequestHash.of(command(Map.of("quantity", 2000))));
    }

    private NotificationCommand command(Map<String, Object> data) {
        return command(new Recipients(CLIENT, List.of()), data);
    }

    private NotificationCommand command(Recipients recipients, Map<String, Object> data) {
        return new NotificationCommand("n-1", new TemplateRef("pif.client-trade-notice", 1), recipients,
                data, new Correlation("test", null, null, null, null, null, null));
    }
}
