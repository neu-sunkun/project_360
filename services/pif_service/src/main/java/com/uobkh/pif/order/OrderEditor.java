package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.extraction.FieldCatalog;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.OrderExtractor.Source;
import com.uobkh.pif.register.Register;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Applies a reviewer's changes to an order in memory: saving an edit and previewing unsaved changes both start
 * here. Fields change one by one; underlyings and clients are replaced as whole lists. Whether a new account exists, and
 * who owns it, comes from the {@link Directory} (Mastersearch); client names and addresses from {@link ClientContacts}
 * (Client 360), whatever the request says.
 */
@Component
public class OrderEditor {
    private static final int MAX_VALUE = 500;
    private static final int MAX_REMARKS = 2000;

    private final Register register;
    private final Directory directory;
    private final ClientContacts contacts;

    public OrderEditor(Register register, Directory directory, ClientContacts contacts) {
        this.register = register;
        this.directory = directory;
        this.contacts = contacts;
    }

    public Result apply(PifOrder order, Changes changes) {
        List<Map<String, Object>> audit = new ArrayList<>();

        Map<String, PifOrder.Field> fields = new LinkedHashMap<>(order.fields());
        if (changes.fields() != null) {
            changes.fields().forEach((key, raw) -> {
                if (!FieldCatalog.isField(key)) throw invalid("UNKNOWN_FIELD", "Unknown field: " + key);
                String value = clean(raw, MAX_VALUE, key);
                String before = order.value(key);
                if (Objects.equals(before, value)) return;
                if (value == null) fields.remove(key);
                else fields.put(key, new PifOrder.Field(value, Source.EDITED));
                audit.add(change("field", key, before, value));
            });
        }

        List<PifOrder.Underlying> underlyings = order.underlyings();
        if (changes.underlyings() != null) {
            List<PifOrder.Underlying> edited = new ArrayList<>();
            Set<String> tickers = new LinkedHashSet<>();
            for (UnderlyingChange change : changes.underlyings()) {
                String ticker = clean(change == null ? null : change.ticker(), 40, "ticker");
                if (ticker == null) throw invalid("UNDERLYING_INVALID", "Every underlying needs a ticker");
                if (!tickers.add(ticker.toUpperCase(Locale.ROOT))) {
                    throw invalid("UNDERLYING_INVALID", "Underlying " + ticker + " is listed twice");
                }
                PifOrder.Underlying previous = order.underlyings().stream()
                        .filter(u -> u.ticker().equalsIgnoreCase(ticker)).findFirst().orElse(null);
                PifOrder.Underlying next = new PifOrder.Underlying(ticker, clean(change.name(), 200, "name"),
                        clean(change.spot(), 40, "spot"), Source.EDITED);
                boolean same = previous != null && Objects.equals(previous.name(), next.name())
                        && Objects.equals(previous.spot(), next.spot());
                edited.add(same ? previous : next);
            }
            if (!edited.equals(order.underlyings())) {
                audit.add(change("underlyings", null, order.underlyings(), edited));
                underlyings = List.copyOf(edited);
            }
        }

        List<PifOrder.Client> clients = order.clients();
        if (changes.clients() != null) {
            List<PifOrder.Client> edited = new ArrayList<>();
            Set<String> accounts = new LinkedHashSet<>();
            for (ClientChange change : changes.clients()) {
                String account = clean(change == null ? null : change.accountNumber(), 20, "accountNumber");
                if (account == null) throw invalid("CLIENT_INVALID", "Every client needs an account number");
                if (!accounts.add(account)) throw invalid("CLIENT_INVALID", "Account " + account + " is listed twice");
                String currency = clean(change.currency(), 3, "currency");
                if (change.amount() != null && change.amount().signum() < 0) {
                    throw invalid("CLIENT_INVALID", "Amount for account " + account + " is negative");
                }
                PifOrder.Client previous = order.clients().stream()
                        .filter(client -> client.accountNumber().equals(account)).findFirst().orElse(null);
                // Mastersearch decides whether a new account exists and who owns it. An account already on the order
                // keeps what was found for it before. ClientContacts (Client 360) supplies the name and address; the
                // register only decides ownership for a legacy client stored without one.
                Optional<ClientContacts.Contact> contact = contacts.byClientId(account);
                PifOrder.Ownership ownership;
                String dealer;
                if (previous == null) {
                    Optional<Directory.Account> found = directory.account(account);
                    dealer = found.map(Directory.Account::dealerCode).orElse(null);
                    ownership = found.isEmpty() ? PifOrder.Ownership.NOT_FOUND
                            : Objects.equals(dealer, order.trCode()) ? PifOrder.Ownership.OWN_TR
                            : found.get().kind() == Directory.Kind.EAM ? PifOrder.Ownership.EAM
                            : PifOrder.Ownership.OTHER_TR;
                } else {
                    ownership = previous.ownership();
                    dealer = ownership != null ? previous.trCode()
                            : register.clientByAccount(account).map(Register.Client::trCode).orElse(null);
                }
                boolean registered = ownership != null ? ownership.owned()
                        : dealer != null && Objects.equals(dealer, order.trCode());
                edited.add(new PifOrder.Client(account, contact.map(ClientContacts.Contact::clientName).orElse(null),
                        contact.map(ClientContacts.Contact::email).orElse(null), dealer, registered, upper(currency),
                        change.amount(), ownership,
                        previous == null ? Map.of() : previous.modelValues(),
                        previous == null ? Map.of() : previous.originalModelValues()));
            }
            if (!edited.equals(order.clients())) {
                audit.add(change("clients", null, order.clients(), edited));
                clients = List.copyOf(edited);
            }
        }

        if (changes.modelClients() != null) {
            List<PifOrder.Client> edited = new ArrayList<>(clients);
            for (ModelClientChange modelChange : changes.modelClients()) {
                int index = modelClientIndex(modelChange == null ? null : modelChange.clientKey(), edited.size());
                if (modelChange == null) throw invalid("MODEL_CLIENT_INVALID", "The model client is missing");
                Map<String, String> values = modelValues(modelChange.values());
                PifOrder.Client before = edited.get(index);
                Map<String, String> original = before.originalModelValues().isEmpty()
                        ? before.modelValues() : before.originalModelValues();
                if (!values.equals(before.modelValues())) {
                    edited.set(index, new PifOrder.Client(before.accountNumber(), before.name(), before.email(),
                            before.trCode(), before.registered(), before.currency(), before.amount(), before.ownership(),
                            values, original));
                    audit.add(change("modelClient", modelChange.clientKey(), before.modelValues(), values));
                }
            }
            clients = List.copyOf(edited);
        }

        String feeRemarks = order.feeRemarks();
        if (changes.feeRemarksChanged()) {
            String value = clean(changes.feeRemarks(), MAX_REMARKS, "feeRemarks");
            if (!Objects.equals(value, feeRemarks)) {
                audit.add(change("feeRemarks", null, feeRemarks, value));
                feeRemarks = value;
            }
        }
        return new Result(order.withContent(fields, underlyings, clients, feeRemarks), audit);
    }

    private static String clean(String raw, int max, String name) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip();
        if (value.length() > max) throw invalid("VALUE_TOO_LONG", name + " exceeds " + max + " characters");
        return value;
    }

    private static String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private static Map<String, String> modelValues(Map<String, String> raw) {
        if (raw == null) throw invalid("MODEL_CLIENT_INVALID", "Every model client needs values");
        Map<String, String> values = new LinkedHashMap<>();
        raw.forEach((key, value) -> {
            if (ModelFields.FIELDS.stream().noneMatch(field -> field.key().equals(key))) {
                throw invalid("MODEL_CLIENT_INVALID", "Unknown model field: " + key);
            }
            String clean = clean(value, MAX_VALUE, key);
            values.put(key, clean);
        });
        for (ModelFields.Field field : ModelFields.FIELDS) values.putIfAbsent(field.key(), null);
        return values;
    }

    private static int modelClientIndex(String key, int size) {
        if (key == null || !key.startsWith("client-")) {
            throw invalid("MODEL_CLIENT_INVALID", "The model client key is invalid");
        }
        try {
            int index = Integer.parseInt(key.substring("client-".length()));
            if (index < 0 || index >= size) throw new NumberFormatException();
            return index;
        } catch (NumberFormatException invalid) {
            throw invalid("MODEL_CLIENT_INVALID", "The model client key is unknown");
        }
    }

    private static Map<String, Object> change(String what, String key, Object from, Object to) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("change", what);
        if (key != null) change.put("field", key);
        change.put("from", from);
        change.put("to", to);
        return change;
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    /**
     * What the reviewer changed. A null list or map leaves that part as it is; {@code feeRemarksChanged} says
     * whether {@code feeRemarks} was sent at all (null or blank then clears it).
     */
    public record Changes(Map<String, String> fields, List<UnderlyingChange> underlyings, List<ClientChange> clients,
                          boolean feeRemarksChanged, String feeRemarks, List<ModelClientChange> modelClients) {
        public Changes(Map<String, String> fields, List<UnderlyingChange> underlyings, List<ClientChange> clients,
                       boolean feeRemarksChanged, String feeRemarks) {
            this(fields, underlyings, clients, feeRemarksChanged, feeRemarks, null);
        }

        public boolean isEmpty() {
            return fields == null && underlyings == null && clients == null && !feeRemarksChanged
                    && modelClients == null;
        }
    }

    public record UnderlyingChange(String ticker, String name, String spot) { }

    public record ClientChange(String accountNumber, String currency, BigDecimal amount) { }

    public record ModelClientChange(String clientKey, Map<String, String> values) { }

    /** The order with the changes applied, and one audit entry per actual change (empty when nothing changed). */
    public record Result(PifOrder order, List<Map<String, Object>> changes) { }
}
