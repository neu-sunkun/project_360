package com.uobkh.pif.order;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.Amounts;
import com.uobkh.pif.extraction.FieldCatalog;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.ProductCatalog;
import com.uobkh.pif.extraction.OrderExtractor.Source;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks shown on the review screen. A blocking flag stops Submit; a warning only asks the verifier to look.
 */
@Component
public class OrderValidation {
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");

    /** Who the sender and each client are: EKS dev testing may show these as warnings instead of blocks. */
    private static final java.util.Set<String> OWNERSHIP_CODES = java.util.Set.of("SENDER_OWNERSHIP_UNRESOLVED",
            "CLIENT_NOT_FOUND", "CLIENT_NOT_REGISTERED_TO_TR", "CLIENT_WITHOUT_EMAIL", "ACCOUNT_NOT_FOUND",
            "ACCOUNT_OF_ANOTHER_TR");

    private final List<String> mandatory;
    private final boolean ownershipWarnOnly;

    public OrderValidation(PifProperties properties) {
        this(properties, false);
    }

    /**
     * {@code ownershipWarnOnly} is EKS dev testing only ({@code pif.test.ownership-checks-warn-only}): the sender and
     * client register/ownership checks are still shown but do not block Submit. Refused under uat and prod
     * (DevOnlyTestFlags).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public OrderValidation(PifProperties properties,
                           @org.springframework.beans.factory.annotation.Value(
                                   "${pif.test.ownership-checks-warn-only:false}") boolean ownershipWarnOnly) {
        this.mandatory = properties.validation().mandatoryFields();
        this.ownershipWarnOnly = ownershipWarnOnly;
    }

    public List<Flag> check(PifOrder order) {
        List<Flag> flags = checkAll(order);
        if (!ownershipWarnOnly) return flags;
        return flags.stream().map(flag -> OWNERSHIP_CODES.contains(flag.code()) && flag.blocking()
                ? new Flag(flag.code(), flag.field(), flag.message(), false) : flag).toList();
    }

    /**
     * An order made by the batch-test extraction: its clients carry the {@link ModelFields} values. It is checked on
     * those fields only, never on the catalog fields (issuer, currency, ...) the extraction does not read.
     */
    public static boolean batchExtraction(PifOrder order) {
        return order.clients().stream().anyMatch(client -> !client.modelValues().isEmpty());
    }

    private List<Flag> checkAll(PifOrder order) {
        if (batchExtraction(order)) return checkBatch(order);
        List<Flag> flags = new ArrayList<>();
        for (String key : mandatory) {
            String value = order.value(key);
            if (value == null || value.isBlank()) {
                flags.add(new Flag("MISSING_FIELD", key, label(key) + " is required", true));
            }
        }
        order.fields().forEach((key, field) -> {
            if (field.source() == Source.FREE_TEXT || field.source() == Source.MODEL) {
                flags.add(new Flag("READ_FROM_FREE_TEXT", key, label(key) + " was read from free text: check it",
                        false));
            }
        });
        if (order.clients().isEmpty()) {
            flags.add(new Flag("NO_CLIENT", null, "No registered client was found in the email", true));
        }
        senderAndClientChecks(order, flags);
        String currency = order.value("currency");
        String size = order.value("size");
        if (currency != null && size != null) {
            Matcher sizeCurrency = CURRENCY.matcher(size.toUpperCase(Locale.ROOT));
            if (sizeCurrency.find() && !sizeCurrency.group(1).equals(currency.strip().toUpperCase(Locale.ROOT))) {
                flags.add(new Flag("CURRENCY_MISMATCH", "currency",
                        "The size is in " + sizeCurrency.group(1) + " but the currency is " + currency, true));
            }
        }
        for (PifOrder.Underlying underlying : order.underlyings()) {
            if (underlying.spot() == null || underlying.spot().isBlank()) {
                flags.add(new Flag("UNDERLYING_WITHOUT_SPOT", underlying.ticker(),
                        underlying.ticker() + " needs an initial spot reference price", true));
            }
        }
        clientSizes(order, currency, size, flags);
        return flags;
    }

    /** The sender's TR mapping, then each client's ownership and register entry. */
    private static void senderAndClientChecks(PifOrder order, List<Flag> flags) {
        if (order.trCode() == null || order.trCode().isBlank()) {
            flags.add(new Flag("SENDER_OWNERSHIP_UNRESOLVED", null,
                    "The sender has no resolved TR/EAM dealer mapping; the order cannot be submitted", true));
        }
        for (PifOrder.Client client : order.clients()) {
            if (client.ownership() != null && !client.ownership().owned()) {
                flags.add(ownershipFlag(client, order.trCode()));
                continue;
            }
            // With an ownership, Mastersearch has said the account exists; the register only supplies its address.
            if (client.ownership() == null && client.name() == null) {
                flags.add(new Flag("CLIENT_NOT_FOUND", null,
                        "Account " + client.accountNumber() + " is not in the client register", true));
            } else if (!client.registered()) {
                flags.add(new Flag("CLIENT_NOT_REGISTERED_TO_TR", null,
                        who(client) + " is not registered under " + order.trCode(), true));
            } else if (client.email() == null || client.email().isBlank()) {
                flags.add(new Flag("CLIENT_WITHOUT_EMAIL", null,
                        who(client) + " has no email address in the client register", true));
            }
        }
    }

    /**
     * A batch-extraction order: sender, ownership and register checks, then each client's own product: every missing
     * field of that product blocks, under the product's label. A client whose product is not one of the catalog's
     * blocks on that alone; its other fields are not guessed at.
     */
    private static List<Flag> checkBatch(PifOrder order) {
        List<Flag> flags = new ArrayList<>();
        senderAndClientChecks(order, flags);
        for (PifOrder.Client client : order.clients()) {
            String who = client.name() != null ? client.name()
                    : client.accountNumber() != null ? "Account " + client.accountNumber() : "A client";
            String code = client.modelValues().get("structureType");
            var product = ProductCatalog.of(code);
            if (product.isEmpty()) {
                flags.add(new Flag("PRODUCT_NOT_RECOGNISED", "structureType", code == null || code.isBlank()
                        ? who + ": the product is required"
                        : who + ": \"" + code.strip() + "\" is not a supported product", true));
                continue;
            }
            for (ModelFields.Field field : product.get().fields()) {
                String value = client.modelValues().get(field.key());
                if (value == null || value.isBlank()) {
                    flags.add(new Flag("MISSING_FIELD", field.key(), who + ": " + field.label() + " is required",
                            true));
                }
            }
        }
        return flags;
    }

    /** Each client's amount and currency, and whether the amounts add up to the quoted size. */
    private static void clientSizes(PifOrder order, String currency, String size, List<Flag> flags) {
        String noteCurrency = currency == null ? null : currency.strip().toUpperCase(Locale.ROOT);
        BigDecimal total = BigDecimal.ZERO;
        boolean allAmounts = true;
        for (PifOrder.Client client : order.clients()) {
            String who = client.name() == null ? "Account " + client.accountNumber() : client.name();
            if (client.amount() == null || client.amount().signum() <= 0) {
                flags.add(new Flag("CLIENT_AMOUNT_MISSING", client.accountNumber(),
                        who + " needs an amount greater than zero", true));
                allAmounts = false;
            } else {
                total = total.add(client.amount());
            }
            if (client.currency() == null || client.currency().isBlank()) {
                flags.add(new Flag("CLIENT_CURRENCY_MISMATCH", client.accountNumber(), who + " has no currency", true));
            } else if (noteCurrency != null && !client.currency().equalsIgnoreCase(noteCurrency)) {
                flags.add(new Flag("CLIENT_CURRENCY_MISMATCH", client.accountNumber(),
                        who + " is in " + client.currency() + " but the note is in " + noteCurrency, true));
            }
        }
        BigDecimal quoted = Amounts.parse(size);
        if (allAmounts && !order.clients().isEmpty() && quoted != null && total.compareTo(quoted) != 0) {
            flags.add(new Flag("CLIENT_AMOUNTS_DIFFER_FROM_SIZE", "size",
                    "Client amounts add up to " + total.toPlainString() + " but the quoted size is "
                            + quoted.toPlainString(), false));
        }
    }

    private static String who(PifOrder.Client client) {
        return client.name() != null ? client.name() : "Account " + client.accountNumber();
    }

    public static boolean blocks(List<Flag> flags) {
        return flags.stream().anyMatch(Flag::blocking);
    }

    private static String label(String key) {
        return FieldCatalog.FIELDS.stream().filter(field -> field.key().equals(key))
                .map(FieldCatalog.Field::label).findFirst().orElse(key);
    }

    // A client the dealer directory did not place with the sender: Submit stays blocked until the verifier fixes it.
    private static Flag ownershipFlag(PifOrder.Client client, String trCode) {
        String account = client.accountNumber();
        return switch (client.ownership()) {
            case MISSING -> new Flag("CLIENT_ID_MISSING", null, "A client has no account number in the email", true);
            case NOT_FOUND -> new Flag("ACCOUNT_NOT_FOUND", account, "Account " + account + " was not found", true);
            case OTHER_TR -> new Flag("ACCOUNT_OF_ANOTHER_TR", account, "Account " + account + " belongs to dealer "
                    + client.trCode() + ", not " + trCode + " or an EAM", true);
            default -> throw new IllegalStateException("Owned clients are not flagged");
        };
    }

    public record Flag(String code, String field, String message, boolean blocking) { }
}
