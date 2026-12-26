package com.uobkh.pif.intake;

import com.uobkh.pif.extraction.Amounts;
import com.uobkh.pif.extraction.OrderExtractor;
import com.uobkh.pif.extraction.OrderExtractor.Extraction;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.register.Register.TradingRepresentative;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores one inbound email and, when the sender is accepted, the order extracted from it, in one transaction.
 * Nothing leaves the service here: the workflow case is created after this commits.
 */
@Component
class IntakeRecorder {
    private final InboundEmailRepository emails;
    private final OrderRepository orders;
    private final OrderAuditRepository audit;
    private final SenderCheck senderCheck;
    private final EntraSenderCheck entraSenderCheck;
    private final OrderExtractor extractor;
    private final Register register;
    private final Clock clock;

    IntakeRecorder(InboundEmailRepository emails, OrderRepository orders, OrderAuditRepository audit,
                   SenderCheck senderCheck, EntraSenderCheck entraSenderCheck, OrderExtractor extractor,
                   Register register, Clock clock) {
        this.emails = emails;
        this.orders = orders;
        this.audit = audit;
        this.senderCheck = senderCheck;
        this.entraSenderCheck = entraSenderCheck;
        this.extractor = extractor;
        this.register = register;
        this.clock = clock;
    }

    /** Returns the new order's id, or empty when the email was set aside or had already been read. */
    @Transactional
    public Optional<UUID> record(InboundEmail email, String mailboxRef) {
        if (emails.exists(email.messageId())) return Optional.empty();
        Instant now = clock.instant();
        // Out-of-office replies, bounces and reports can come from an allowed sender: set aside before anything else.
        String automatic = AutomaticMail.reason(email.raw());
        if (automatic != null) {
            emails.insert(email, mailboxRef, "REJECTED", "AUTOMATIC_MAIL", automatic, now);
            return Optional.empty();
        }
        SenderCheck.Result result = senderCheck.check(email);
        if (result instanceof SenderCheck.Rejected rejected) {
            emails.insert(email, mailboxRef, "REJECTED", rejected.code(), rejected.reason(), now);
            return Optional.empty();
        }
        // The sender becomes the case approver, so it must exist (and be active) in Entra, as on the Graph path. An
        // unreachable directory throws: the transaction rolls back and the poller retries the message later.
        Optional<SenderCheck.Rejected> directoryRejection = entraSenderCheck.check(email.from());
        if (directoryRejection.isPresent()) {
            emails.insert(email, mailboxRef, "REJECTED", directoryRejection.get().code(),
                    directoryRejection.get().reason(), now);
            return Optional.empty();
        }
        TradingRepresentative tr = ((SenderCheck.Accepted) result).tr();
        long emailId = emails.insert(email, mailboxRef, "ACCEPTED", null, null, now);

        Extraction extraction = extractor.extract(email.subject(), email.textBody());
        Map<String, PifOrder.Field> fields = new LinkedHashMap<>();
        extraction.fields().forEach((key, field) -> fields.put(key, new PifOrder.Field(field.value(), field.source())));
        List<PifOrder.Client> clients = clients(extraction, tr);
        if (clients.size() == 1) {
            // One client takes the whole quoted size; with several, the verifier splits it.
            PifOrder.Client only = clients.getFirst();
            String size = fields.get("size") == null ? null : fields.get("size").value();
            String currency = fields.get("currency") == null ? null : fields.get("currency").value();
            clients = List.of(new PifOrder.Client(only.accountNumber(), only.name(), only.email(), only.trCode(),
                    only.registered(), currency, Amounts.parse(size)));
        }
        List<PifOrder.Underlying> underlyings = extraction.underlyings().stream()
                .map(u -> new PifOrder.Underlying(u.ticker(), u.name(), u.spot(), u.source())).toList();

        UUID id = UUID.randomUUID();
        orders.insert(new PifOrder(id, emailId, tr.code(), tr.name(), tr.email(), PifOrder.Status.RECEIVED, 1,
                fields, underlyings, clients, extraction.feeRemarks(), null, null, null, null, null, null, null,
                null, null, null, now, now));
        audit.record(id, "RECEIVED", tr.email(), Map.of("messageId", email.messageId(),
                "subject", email.subject() == null ? "" : email.subject()), now);
        audit.record(id, "EXTRACTED", "pif-service", Map.of("extractor", extractor.getClass().getSimpleName(),
                "fieldsFound", fields.size(), "clientsFound", clients.size()), now);
        return Optional.of(id);
    }

    /** Clients come from the register, by account number, or by name among the TR's own clients. */
    private List<PifOrder.Client> clients(Extraction extraction, TradingRepresentative tr) {
        List<PifOrder.Client> clients = new ArrayList<>();
        for (String account : extraction.accountNumbers()) {
            clients.add(register.clientByAccount(account)
                    .map(client -> new PifOrder.Client(client.accountNumber(), client.name(), client.email(),
                            client.trCode(), client.trCode().equals(tr.code()), null, null))
                    .orElseGet(() -> new PifOrder.Client(account, null, null, null, false, null, null)));
        }
        if (clients.isEmpty()) {
            for (Register.Client client : register.clientsOfTr(tr.code())) {
                boolean named = extraction.clientNames().stream()
                        .anyMatch(name -> name.toLowerCase(Locale.ROOT).equals(client.name().toLowerCase(Locale.ROOT)));
                if (named) {
                    clients.add(new PifOrder.Client(client.accountNumber(), client.name(), client.email(),
                            client.trCode(), true, null, null));
                }
            }
        }
        return clients;
    }
}
