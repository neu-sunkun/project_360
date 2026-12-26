package com.uobkh.pif.intake;

import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.workflow.CaseStarter;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * A mailbox order's clients take their name and address from the client contacts (Client 360 when deployed), keyed by
 * the Bedrock clientId. The local register has no entry for this account. All data is synthetic.
 */
class MailboxOrdersClientContactsTest {
    private static final String ACCOUNT = "0012345";
    private static final Register EMPTY_REGISTER = new Register() {
        public Optional<TradingRepresentative> trByEmail(String email) { return Optional.empty(); }
        public Optional<Client> clientByAccount(String accountNumber) { return Optional.empty(); }
        public List<Client> clientsOfTr(String trCode) { return List.of(); }
    };
    private static final Directory MASTERSEARCH = new Directory() {
        public List<Dealer> dealersByEmail(String email) { return List.of(); }
        public Optional<Account> account(String accountNumber) {
            return ACCOUNT.equals(accountNumber) ? Optional.of(new Account("TR101", Kind.TR)) : Optional.empty();
        }
    };

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void aFoundClientCarriesClient360sNameAndEmail() {
        PifOrder order = orderWith(clientId -> ACCOUNT.equals(clientId)
                ? Optional.of(new ClientContacts.Contact("Tan Ah Kow", "tan@example.com")) : Optional.empty());

        assertThat(order.clients()).singleElement().satisfies(client -> {
            assertThat(client.accountNumber()).isEqualTo(ACCOUNT);
            assertThat(client.name()).isEqualTo("Tan Ah Kow");
            assertThat(client.email()).isEqualTo("tan@example.com");
        });
        assertThat(codes(order)).doesNotContain("CLIENT_WITHOUT_EMAIL");
    }

    @Test
    void aClientClient360DoesNotKnowHasNoNameOrEmail() {
        PifOrder order = orderWith(clientId -> Optional.empty());

        assertThat(order.clients()).singleElement().satisfies(client -> {
            assertThat(client.name()).isNull();
            assertThat(client.email()).isNull();
        });
        assertThat(codes(order)).contains("CLIENT_WITHOUT_EMAIL");
    }

    private PifOrder orderWith(ClientContacts contacts) {
        MailboxOrders orders = new MailboxOrders(mock(IntakeExtractionRepository.class), mock(OrderRepository.class),
                mock(OrderAuditRepository.class), MASTERSEARCH, EMPTY_REGISTER, contacts, mock(EntraSenderCheck.class),
                mock(CaseStarter.class),
                mock(TransactionTemplate.class), json, Clock.systemUTC(), false);
        String clients = json.writeValueAsString(List.of(Map.of("values", Map.of(
                "clientId", ACCOUNT, "structureType", "FCN", "sharesOrNotional", "USD 100,000"))));
        return orders.order(new IntakeExtractionRepository.Extracted(1, "tr@example.com", "Order", "[\"TR101\"]",
                clients, "EXTRACTED", null));
    }

    private static List<String> codes(PifOrder order) {
        return new OrderValidation(OrderTestData.properties()).check(order).stream().map(OrderValidation.Flag::code)
                .toList();
    }
}
