package com.uobkh.pif.order;

import com.uobkh.pif.extraction.OrderExtractor.Source;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A PIF order: one accepted order email, the fields read from it and edited by the verifier, and the clients it
 * is for. The workflow case decides what happens next; this record holds the data and what was done with it.
 */
public record PifOrder(
        UUID id,
        long inboundEmailId,
        String trCode,
        String trName,
        String trEmail,
        Status status,
        int version,
        Map<String, Field> fields,
        List<Underlying> underlyings,
        List<Client> clients,
        // Internal only: goes to the Products Desk email, never to a client.
        String feeRemarks,
        Long caseId,
        String caseNumber,
        String processInstanceId,
        String caseError,
        Integer submittedVersion,
        String submittedBy,
        Instant submittedAt,
        // Notification template versions accepted at Submit; the send uses exactly these.
        Map<String, Integer> templateVersions,
        String returnNote,
        Instant sentAt,
        Instant createdAt,
        Instant updatedAt
) {
    /**
     * RECEIVED until the workflow case exists, then AWAITING_VERIFICATION. SUBMITTED and RETURNED record the
     * verifier's decision; SENT means the PIF and order emails were handed to the Notification Service.
     */
    public enum Status { RECEIVED, AWAITING_VERIFICATION, SUBMITTED, SENT, RETURNED, CANCELLED }

    public record Field(String value, Source source) { }

    /** An underlying and its initial spot reference price, printed on the PIF. */
    public record Underlying(String ticker, String name, String spot, Source source) { }

    /**
     * A client the order is for, as found in the client register ({@code registered} is false when not the TR's),
     * with the amount placed for that client. Mailbox intake also records {@code ownership} from the dealer directory
     * (see {@link Ownership}); null on orders from before it, or from the Mailpit path.
     */
    public record Client(String accountNumber, String name, String email, String trCode, boolean registered,
                         String currency, BigDecimal amount, Ownership ownership,
                         Map<String, String> modelValues, Map<String, String> originalModelValues) {
        public Client(String accountNumber, String name, String email, String trCode, boolean registered,
                      String currency, BigDecimal amount) {
            this(accountNumber, name, email, trCode, registered, currency, amount, null, Map.of(), Map.of());
        }

        public Client(String accountNumber, String name, String email, String trCode, boolean registered,
                      String currency, BigDecimal amount, Ownership ownership) {
            this(accountNumber, name, email, trCode, registered, currency, amount, ownership, Map.of(), Map.of());
        }

        public Client(String accountNumber, String name, String email, String trCode, boolean registered,
                      String currency, BigDecimal amount, Ownership ownership,
                      Map<String, String> modelValues, Map<String, String> originalModelValues) {
            this.accountNumber = accountNumber;
            this.name = name;
            this.email = email;
            this.trCode = trCode;
            this.registered = registered;
            this.currency = currency;
            this.amount = amount;
            this.ownership = ownership;
            this.modelValues = immutable(modelValues);
            this.originalModelValues = immutable(originalModelValues);
        }

        private static Map<String, String> immutable(Map<String, String> values) {
            if (values == null || values.isEmpty()) return Map.of();
            return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }

    /**
     * Whose account it is, by its dealer: the sending TR's own (OWN_TR) or an EAM's (EAM) may proceed; another TR's
     * (OTHER_TR), an unknown account (NOT_FOUND) or no account number in the email (MISSING) block Submit.
     */
    public enum Ownership {
        OWN_TR, EAM, OTHER_TR, NOT_FOUND, MISSING;

        public boolean owned() { return this == OWN_TR || this == EAM; }
    }

    public String value(String key) {
        Field field = fields.get(key);
        return field == null ? null : field.value();
    }

    public PifOrder withContent(Map<String, Field> fields, List<Underlying> underlyings, List<Client> clients,
                                String feeRemarks) {
        return new PifOrder(id, inboundEmailId, trCode, trName, trEmail, status, version, fields, underlyings,
                clients, feeRemarks, caseId, caseNumber, processInstanceId, caseError, submittedVersion, submittedBy,
                submittedAt, templateVersions, returnNote, sentAt, createdAt, updatedAt);
    }
}
