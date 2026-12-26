package com.uobkh.pif.intake;

import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.workflow.CaseStarter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A mailbox order's trName is the TR's name: the register's (local fixture), else the Entra display name, and the
 * sender's email only when Entra is disabled. trEmail stays the email. All data is synthetic.
 */
class MailboxOrdersTrNameTest {
    private static final String SENDER = "synthetic.tr@uobkh.com";
    private static final Directory NO_ACCOUNTS = new Directory() {
        public List<Dealer> dealersByEmail(String email) { return List.of(); }
        public Optional<Account> account(String accountNumber) { return Optional.empty(); }
    };

    private final JsonMapper json = JsonMapper.builder().build();
    private final EntraSenderCheck entra = mock(EntraSenderCheck.class);
    private final IntakeExtractionRepository emails = mock(IntakeExtractionRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private Register register = register(Optional.empty());

    @Test
    void theEntraDisplayNameIsTheTrName() {
        when(entra.enabled()).thenReturn(true);
        when(entra.displayName(SENDER)).thenReturn(Optional.of("Synthetic Trader"));

        PifOrder order = mailboxOrders().order(email());

        assertThat(order.trName()).isEqualTo("Synthetic Trader");
        assertThat(order.trEmail()).isEqualTo(SENDER);
    }

    @Test
    void aRegisterEntryWinsForLocalFixtures() {
        register = register(Optional.of(new Register.TradingRepresentative("TR101", "Fixture Trader", SENDER)));
        when(entra.enabled()).thenReturn(true);
        when(entra.displayName(SENDER)).thenReturn(Optional.of("Synthetic Trader"));

        assertThat(mailboxOrders().order(email()).trName()).isEqualTo("Fixture Trader");
    }

    @Test
    void withEntraDisabledTheEmailIsTheLastResort() {
        when(entra.enabled()).thenReturn(false);

        assertThat(mailboxOrders().order(email()).trName()).isEqualTo(SENDER);
        verify(entra, never()).displayName(any());
    }

    @Test
    void anEntraAccountWithoutANameFallsBackToTheEmail() {
        when(entra.enabled()).thenReturn(true);
        when(entra.displayName(SENDER)).thenReturn(Optional.empty());

        assertThat(mailboxOrders().order(email()).trName()).isEqualTo(SENDER);
    }

    @Test
    void anUnavailableEntraMakesTheOrderWaitForTheSweep() {
        when(entra.enabled()).thenReturn(true);
        when(entra.displayName(SENDER)).thenThrow(new Directory.Unavailable("Entra directory lookup failed"));
        when(emails.extracted(7L)).thenReturn(Optional.of(email()));
        when(emails.awaitingOrder(anyInt())).thenReturn(List.of(7L));
        when(emails.attachOrder(eq(7L), any())).thenReturn(true);
        when(transactions.execute(any())).thenAnswer(call ->
                call.<TransactionCallback<?>>getArgument(0).doInTransaction(mock(TransactionStatus.class)));
        MailboxOrders mailbox = mailboxOrders();

        mailbox.create(7L);
        verify(orders, never()).insert(any());

        doReturn(Optional.of("Synthetic Trader")).when(entra).displayName(SENDER);
        mailbox.sweep();
        ArgumentCaptor<PifOrder> inserted = ArgumentCaptor.forClass(PifOrder.class);
        verify(orders).insert(inserted.capture());
        assertThat(inserted.getValue().trName()).isEqualTo("Synthetic Trader");
    }

    private MailboxOrders mailboxOrders() {
        return new MailboxOrders(emails, orders, mock(OrderAuditRepository.class), NO_ACCOUNTS, register,
                (ClientContacts) clientId -> Optional.empty(), entra, mock(CaseStarter.class), transactions, json,
                Clock.systemUTC(), false);
    }

    private static IntakeExtractionRepository.Extracted email() {
        return new IntakeExtractionRepository.Extracted(7, SENDER, "Order", "[\"TR101\"]",
                "[{\"values\":{\"clientId\":\"0012345\",\"structureType\":\"FCN\"}}]", "EXTRACTED", null);
    }

    private static Register register(Optional<Register.TradingRepresentative> tr) {
        return new Register() {
            public Optional<TradingRepresentative> trByEmail(String email) { return tr; }
            public Optional<Client> clientByAccount(String accountNumber) { return Optional.empty(); }
            public List<Client> clientsOfTr(String trCode) { return List.of(); }
        };
    }
}
