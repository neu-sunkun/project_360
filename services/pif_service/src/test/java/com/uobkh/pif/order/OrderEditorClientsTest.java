package com.uobkh.pif.order;

import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.register.Register;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A reviewer's client list edit: whether each account exists, and who owns it, is Mastersearch's answer. The client
 * register only supplies names and addresses, and here has no entry for these accounts.
 */
class OrderEditorClientsTest {
    private static final Register EMPTY_REGISTER = new Register() {
        public Optional<TradingRepresentative> trByEmail(String email) { return Optional.empty(); }
        public Optional<Client> clientByAccount(String accountNumber) { return Optional.empty(); }
        public List<Client> clientsOfTr(String trCode) { return List.of(); }
    };

    /** Mastersearch, as far as this test needs it: the accounts it knows and their dealers. */
    private static Directory mastersearch(Map<String, String> dealerByAccount) {
        return new Directory() {
            public List<Dealer> dealersByEmail(String email) { return List.of(); }
            public Optional<Account> account(String accountNumber) {
                return Optional.ofNullable(dealerByAccount.get(accountNumber))
                        .map(dealer -> new Account(dealer, Kind.of(dealer)));
            }
        };
    }

    @Test
    void anAddedAccountIsCheckedInMastersearch() {
        OrderEditor editor = new OrderEditor(EMPTY_REGISTER, mastersearch(Map.of(
                "1229292", "E001", "1225041", "TR101", "1227510", "TR999")), clientId -> Optional.empty());

        PifOrder edited = editor.apply(OrderTestData.order(), new OrderEditor.Changes(null, null, List.of(
                change("1229292"), change("1225041"), change("1227510"), change("1234038")), false, null)).order();

        assertThat(edited.clients()).extracting(PifOrder.Client::accountNumber, PifOrder.Client::ownership,
                        PifOrder.Client::registered)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("1229292", PifOrder.Ownership.EAM, true),
                        org.assertj.core.groups.Tuple.tuple("1225041", PifOrder.Ownership.OWN_TR, true),
                        org.assertj.core.groups.Tuple.tuple("1227510", PifOrder.Ownership.OTHER_TR, false),
                        org.assertj.core.groups.Tuple.tuple("1234038", PifOrder.Ownership.NOT_FOUND, false));
        assertThat(new OrderValidation(OrderTestData.properties()).check(edited))
                .extracting(OrderValidation.Flag::code)
                .contains("ACCOUNT_OF_ANOTHER_TR", "ACCOUNT_NOT_FOUND")
                .doesNotContain("CLIENT_NOT_FOUND");
    }

    @Test
    void anAddedAccountTakesItsNameAndEmailFromClientContacts() {
        ClientContacts client360 = clientId -> "0012345".equals(clientId)
                ? Optional.of(new ClientContacts.Contact("Tan Ah Kow", "tan@example.com")) : Optional.empty();
        OrderEditor editor = new OrderEditor(EMPTY_REGISTER, mastersearch(Map.of("0012345", "TR101", "1234038", "TR101")),
                client360);

        PifOrder edited = editor.apply(OrderTestData.order(), new OrderEditor.Changes(null, null, List.of(
                change("0012345"), change("1234038")), false, null)).order();

        assertThat(edited.clients()).extracting(PifOrder.Client::accountNumber, PifOrder.Client::name,
                        PifOrder.Client::email)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("0012345", "Tan Ah Kow", "tan@example.com"),
                        org.assertj.core.groups.Tuple.tuple("1234038", null, null));
    }

    private static OrderEditor.ClientChange change(String account) {
        return new OrderEditor.ClientChange(account, "USD", new BigDecimal("37500"));
    }
}
