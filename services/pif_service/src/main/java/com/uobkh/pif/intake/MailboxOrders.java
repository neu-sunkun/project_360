package com.uobkh.pif.intake;

import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.extraction.Amounts;
import com.uobkh.pif.extraction.OrderExtractor.Source;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.workflow.CaseStarter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns an extracted mailbox email into a PIF order, then opens its case.
 *
 * <p>Each Bedrock client becomes an order client, with its ownership from the {@link Directory}: the account's dealer
 * is one of the sender's codes (OWN_TR) or an EAM (EAM), else OTHER_TR, NOT_FOUND, or MISSING when the email gave no
 * account number. Unowned clients are flagged and block Submit (OrderValidation); the order and case still open. Client
 * names and addresses come only from {@link ClientContacts} (Client 360 when deployed). The order-level terms (structure type, tenor, strike, coupon,
 * underlyings and spots) are the first client's, where Bedrock repeats shared terms for every client.
 *
 * <p>The order and the email's link to it commit together, so two replicas make one order. When the sender has a
 * resolved dealer code, the case opens after the commit through Case API's idempotent intake route. An accepted
 * Entra sender with no dealer mapping remains a visible, unresolved review order and never starts a case with a
 * fabricated owner. A sweep retries both steps for anything left behind (the directory or Case API was unavailable,
 * or a replica stopped).
 */
@Component
public class MailboxOrders {
    private static final Logger log = LoggerFactory.getLogger(MailboxOrders.class);
    private static final int SWEEP_BATCH = 20;

    private final IntakeExtractionRepository emails;
    private final OrderRepository orders;
    private final OrderAuditRepository audit;
    private final Directory directory;
    private final Register register;
    private final ClientContacts contacts;
    private final EntraSenderCheck entra;
    private final CaseStarter cases;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final Clock clock;
    private final boolean allowUnresolvedOwner;

    /** {@code allowUnresolvedOwner}: EKS dev testing only, see {@link CaseStarter}; the sweep retries those orders too. */
    public MailboxOrders(IntakeExtractionRepository emails, OrderRepository orders, OrderAuditRepository audit,
                         Directory directory, Register register, ClientContacts contacts, EntraSenderCheck entra,
                         CaseStarter cases,
                         TransactionTemplate transactions,
                         JsonMapper json, Clock clock,
                         @Value("${pif.test.allow-unresolved-owner-case:false}") boolean allowUnresolvedOwner) {
        this.allowUnresolvedOwner = allowUnresolvedOwner;
        this.emails = emails;
        this.orders = orders;
        this.audit = audit;
        this.directory = directory;
        this.register = register;
        this.contacts = contacts;
        this.entra = entra;
        this.cases = cases;
        this.transactions = transactions;
        this.json = json;
        this.clock = clock;
    }

    /** Makes the order for this extracted email (if it has none yet) and opens its case. */
    public void create(long emailId) {
        var extracted = emails.extracted(emailId);
        if (extracted.isEmpty()) return;
        PifOrder order;
        try {
            order = order(extracted.get());
        } catch (Directory.Unavailable | ServiceTokens.ServiceUnavailable later) {
            log.warn("Order for mailbox email {} waits: the directory is unavailable", emailId);
            return;
        }
        Boolean created = transactions.execute(status -> {
            orders.insert(order);
            if (!emails.attachOrder(emailId, order.id())) {
                status.setRollbackOnly();
                return false;
            }
            Instant now = clock.instant();
            audit.record(order.id(), "RECEIVED", order.trEmail(), Map.of("inboundEmailId", emailId), now);
            if (extracted.get().extractionFailed()) {
                audit.record(order.id(), "EXTRACTION_FAILED", "pif-service",
                        Map.of("errorCode", extracted.get().extractionErrorCode()), now);
            } else {
                audit.record(order.id(), "EXTRACTED", "pif-service", Map.of("extractor", "bedrock",
                        "clientsFound", order.clients().size(), "fieldsFound", order.fields().size()), now);
            }
            audit.record(order.id(), "OWNERSHIP_CHECKED", "pif-service", ownership(order), now);
            return true;
        });
        if (!Boolean.TRUE.equals(created)) return;
        log.info("Mailbox email {} became order {} with {} client(s)", emailId, order.id(), order.clients().size());
        cases.startFromMailbox(order.id());
    }

    /** Retries orders the runner could not make, and cases that did not open. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    void sweep() {
        for (long emailId : emails.awaitingOrder(SWEEP_BATCH)) {
            try {
                create(emailId);
            } catch (RuntimeException failure) {
                log.warn("Could not make the order for mailbox email {}", emailId, failure);
            }
        }
        Instant settled = clock.instant().minus(Duration.ofMinutes(1));
        for (UUID orderId : emails.ordersWithoutCase(settled, SWEEP_BATCH, allowUnresolvedOwner)) cases.startFromMailbox(orderId);
    }

    PifOrder order(IntakeExtractionRepository.Extracted email) {
        List<String> codes = new ArrayList<>();
        if (email.dealerCodesJson() != null) json.readTree(email.dealerCodesJson()).forEach(code -> codes.add(code.asString()));
        List<JsonNode> extracted = new ArrayList<>();
        if (!email.extractionFailed()) json.readTree(email.clientsJson()).forEach(extracted::add);

        Map<String, PifOrder.Field> fields = new LinkedHashMap<>();
        Map<String, String> first = extracted.isEmpty() ? Map.of() : values(extracted.getFirst());
        put(fields, "product", first.get("structureType"));
        put(fields, "tenor", first.get("tenor"));
        put(fields, "strike", first.get("strikeLevel"));
        put(fields, "coupon", first.get("couponRate"));

        List<PifOrder.Underlying> underlyings = new ArrayList<>();
        List<String> tickers = split(first.get("underlyingAssets")), spots = split(first.get("initialSpotReferencePrice"));
        for (int i = 0; i < tickers.size(); i++) {
            underlyings.add(new PifOrder.Underlying(tickers.get(i), null, i < spots.size() ? spots.get(i) : null, Source.MODEL));
        }

        Set<String> sender = new LinkedHashSet<>(codes);
        List<PifOrder.Client> clients = new ArrayList<>();
        for (JsonNode node : extracted) {
            Map<String, String> values = values(node);
            String account = values.get("clientId");
            PifOrder.Ownership ownership;
            String dealer = null;
            if (account == null) {
                ownership = PifOrder.Ownership.MISSING;
            } else {
                var found = directory.account(account);
                dealer = found.map(Directory.Account::dealerCode).orElse(null);
                ownership = found.isEmpty() ? PifOrder.Ownership.NOT_FOUND
                        : sender.contains(dealer) ? PifOrder.Ownership.OWN_TR
                        : found.get().kind() == Directory.Kind.EAM ? PifOrder.Ownership.EAM
                        : PifOrder.Ownership.OTHER_TR;
            }
            var contact = account == null ? java.util.Optional.<ClientContacts.Contact>empty() : contacts.byClientId(account);
            clients.add(new PifOrder.Client(account, contact.map(ClientContacts.Contact::clientName).orElse(null),
                    contact.map(ClientContacts.Contact::email).orElse(null), dealer, ownership.owned(), null,
                    Amounts.parse(values.get("sharesOrNotional")), ownership, values, values));
        }

        String trName = trName(email);
        Instant now = clock.instant();
        // Entra eligibility is independent of Mastersearch dealer registration. An empty code list is an
        // intentionally unresolved sender owner; keep it null instead of inventing a code or borrowing one from a
        // client account. OrderAccess and OrderValidation keep the resulting order read-only until ownership is known.
        String senderCode = codes.isEmpty() ? null : codes.getFirst();
        return new PifOrder(UUID.randomUUID(), email.id(), senderCode, trName, email.from(),
                PifOrder.Status.RECEIVED, 1, fields, underlyings, clients, null, null, null, null, null, null, null, null,
                null, null, null, now, now);
    }

    /**
     * The TR's name for templates: the register's (local fixture), else the Entra display name, else the email only
     * when Entra is disabled. An Entra lookup that cannot be made throws Directory.Unavailable, so the order waits for
     * the sweep instead of being named by its address.
     */
    private String trName(IntakeExtractionRepository.Extracted email) {
        var registered = register.trByEmail(email.from()).map(Register.TradingRepresentative::name);
        if (registered.isPresent()) return registered.get();
        if (!entra.enabled()) return email.from();
        var name = entra.displayName(email.from()).filter(value -> !value.isBlank());
        if (name.isEmpty()) log.warn("Mailbox email {}: the sender's Entra account has no display name", email.id());
        return name.orElse(email.from());
    }

    private static Map<String, String> values(JsonNode client) {
        Map<String, String> values = new LinkedHashMap<>();
        client.path("values").properties().forEach(entry -> {
            String value = entry.getValue().isString() ? entry.getValue().asString().strip() : null;
            values.put(entry.getKey(), value == null || value.isEmpty() ? null : value);
        });
        return values;
    }

    private static void put(Map<String, PifOrder.Field> fields, String key, String value) {
        if (value != null) fields.put(key, new PifOrder.Field(value, Source.MODEL));
    }

    private static List<String> split(String value) {
        if (value == null) return List.of();
        return java.util.Arrays.stream(value.split(",\\s*")).map(String::strip).filter(part -> !part.isEmpty()).toList();
    }

    private static Map<String, Object> ownership(PifOrder order) {
        Map<String, Object> counts = new LinkedHashMap<>();
        for (PifOrder.Client client : order.clients()) counts.merge(client.ownership().name(), 1, (a, b) -> (int) a + (int) b);
        return counts;
    }
}
