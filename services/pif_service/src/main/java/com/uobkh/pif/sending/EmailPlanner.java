package com.uobkh.pif.sending;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.FieldCatalog;
import com.uobkh.pif.order.PifOrder;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Decides who gets which email for an order and the data each template is rendered with. Sending and the review
 * preview both use it, so the preview shows exactly what will be sent.
 *
 * <p>A client's PIF is rendered from data that holds no internal field, no fee remarks and no other client: a
 * template that names one of those fails to render instead of leaking it. Values are never null (the Notification
 * Service fails a template that names a missing value rather than send a blank), so unset values are "".
 */
@Component
public class EmailPlanner {
    public enum Kind { CLIENT_PIF, PRODUCTS_DESK, RETURN_NOTICE, APPROVAL_REQUEST }
    private static final String APPROVAL_REQUEST_TEMPLATE = "pif.eam-approval-request";

    private final PifProperties.Sending sending;
    private final String testRecipient;

    public EmailPlanner(PifProperties properties) {
        this(properties, "");
    }

    @Autowired
    public EmailPlanner(PifProperties properties, @Value("${pif.test.recipient-override:}") String testRecipient) {
        this.sending = properties.sending();
        this.testRecipient = validatedRecipient(testRecipient);
    }

    /** One PIF email per client, TR in copy, then the internal order email to the Products Desk group. */
    public List<EmailPlan> orderEmails(PifOrder order) {
        List<EmailPlan> plans = new ArrayList<>();
        for (PifOrder.Client client : order.clients()) {
            Map<String, Object> data = clientData(order, client);
            data.put("clientName", text(client.name()));
            data.put("accountNumber", text(client.accountNumber()));
            data.put("clientCurrency", text(client.currency()));
            data.put("clientAmount", amount(client.amount()));
            plans.add(new EmailPlan(Kind.CLIENT_PIF, client.accountNumber(), sending.clientTemplate(),
                    List.of(address(client.email(), client.name())), List.of(), cc(order), data));
        }
        plans.add(new EmailPlan(Kind.PRODUCTS_DESK, null, sending.deskTemplate(), List.of(),
                List.of(sending.deskGroup()), cc(order), deskData(order)));
        return testRecipient.isEmpty() ? plans : plans.stream().map(this::redirectForTest).toList();
    }

    /** Tells the TR the order was returned, with the verifier's note. Internal: the TR may see everything. */
    public EmailPlan returnEmail(PifOrder order, String note) {
        Map<String, Object> data = deskData(order);
        data.put("note", text(note));
        return new EmailPlan(Kind.RETURN_NOTICE, null, sending.returnTemplate(),
                List.of(senderRecipient(order)), List.of(), List.of(), data);
    }

    /** Resolves a notice addressed to the order's sender, with the same dev redirection as other PIF emails. */
    public Address senderRecipient(PifOrder order) {
        return address(testRecipient.isEmpty() ? order.trEmail() : testRecipient, order.trName());
    }

    /** Separate EAM and client requests, all addressed exclusively to the configured dev inbox. */
    public List<EmailPlan> approvalTestEmails(PifOrder order, String reference) {
        if (testRecipient.isEmpty()) return List.of();
        List<EmailPlan> plans = new ArrayList<>();
        plans.add(approvalTestEmail(reference, "EAM"));
        for (int i = 0; i < order.clients().size(); i++) plans.add(approvalTestEmail(reference, "client"));
        return plans;
    }

    private EmailPlan approvalTestEmail(String reference, String approver) {
        return new EmailPlan(Kind.APPROVAL_REQUEST, null, APPROVAL_REQUEST_TEMPLATE,
                List.of(address(testRecipient, "PIF approval test")), List.of(), List.of(),
                Map.of("orderReference", reference, "approver", approver));
    }

    /** Dev test delivery replaces every recipient channel before preview and durable notification enqueue. */
    private EmailPlan redirectForTest(EmailPlan plan) {
        if (testRecipient.isEmpty()) return plan;
        String name = plan.to().isEmpty() ? "PIF Review test" : plan.to().getFirst().name();
        return new EmailPlan(plan.kind(), plan.accountNumber(), plan.templateKey(),
                List.of(address(testRecipient, name)), List.of(), List.of(), plan.data());
    }

    private static String validatedRecipient(String configured) {
        String value = configured == null ? "" : configured.strip();
        if (value.isEmpty()) return "";
        try {
            InternetAddress parsed = new InternetAddress(value, true);
            parsed.validate();
            if (value.contains("\r") || value.contains("\n") || parsed.getPersonal() != null
                    || !value.equals(parsed.getAddress())) {
                throw new AddressException("Expected one plain email address");
            }
            return value;
        } catch (AddressException invalid) {
            throw new IllegalArgumentException("pif.test.recipient-override must be one valid plain email address");
        }
    }

    private static Map<String, Object> clientData(PifOrder order, PifOrder.Client client) {
        Map<String, Object> data = common(order);
        for (FieldCatalog.Field field : FieldCatalog.FIELDS) {
            if (!field.internal()) data.put(field.key(), text(order.value(field.key())));
        }
        // The review extraction contract is per-client and literal. Keep these keys alongside the legacy
        // template model so existing templates remain unchanged while review-specific templates can render the
        // exact value that was previewed and submitted. Only the client's own product's fields: Client Price, for
        // one, reaches the client only for ELN and options, whose fields include it.
        var product = com.uobkh.pif.extraction.ProductCatalog.of(client.modelValues().get("structureType"));
        java.util.Set<String> allowed = product
                .map(found -> found.fields().stream().map(com.uobkh.pif.extraction.ModelFields.Field::key)
                        .collect(java.util.stream.Collectors.toSet()))
                .orElse(java.util.Set.of("structureType", "clientId"));
        client.modelValues().forEach((key, value) -> {
            if (allowed.contains(key)) data.put(key, text(value));
        });
        // One client template for every product: pif-service chooses the rows it shows, in the product's order and
        // under its labels. The product is its own line (productName); the account number stays internal.
        product.ifPresent(found -> {
            data.put("productName", found.name());
            List<Map<String, String>> details = new ArrayList<>();
            for (var field : found.fields()) {
                if (field.key().equals("structureType") || field.key().equals("clientId")) continue;
                details.add(Map.of("label", field.label(), "value", text(client.modelValues().get(field.key()))));
            }
            data.put("details", details);
        });
        return data;
    }

    private static Map<String, Object> deskData(PifOrder order) {
        Map<String, Object> data = common(order);
        for (FieldCatalog.Field field : FieldCatalog.FIELDS) data.put(field.key(), text(order.value(field.key())));
        if (!order.clients().isEmpty()) order.clients().getFirst().modelValues()
                .forEach((key, value) -> data.put(key, text(value)));
        List<Map<String, Object>> clients = new ArrayList<>();
        for (PifOrder.Client client : order.clients()) {
            clients.add(Map.of("name", text(client.name()), "accountNumber", text(client.accountNumber()),
                    "currency", text(client.currency()), "amount", amount(client.amount())));
        }
        data.put("clients", clients);
        data.put("clientNames", order.clients().stream()
                .map(client -> client.name() == null ? client.accountNumber() : client.name())
                .collect(Collectors.joining(", ")));
        data.put("feeRemarks", text(order.feeRemarks()));
        return data;
    }

    private static Map<String, Object> common(PifOrder order) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.id().toString());
        data.put("caseNumber", text(order.caseNumber()));
        data.put("trCode", text(order.trCode()));
        data.put("trName", text(order.trName()));
        data.put("trEmail", text(order.trEmail()));
        List<Map<String, Object>> underlyings = new ArrayList<>();
        for (PifOrder.Underlying underlying : order.underlyings()) {
            underlyings.add(Map.of("ticker", text(underlying.ticker()), "name", text(underlying.name()),
                    "spot", text(underlying.spot())));
        }
        data.put("underlyings", underlyings);
        return data;
    }

    private static List<Address> cc(PifOrder order) {
        return List.of(address(order.trEmail(), order.trName()));
    }

    private static Address address(String email, String name) {
        return new Address(email, name);
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static String amount(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    public record Address(String email, String name) { }

    /**
     * One email to send: either explicit {@code to} addresses or a Notification Service recipient group, with the
     * template key and the data to render it with.
     */
    public record EmailPlan(Kind kind, String accountNumber, String templateKey, List<Address> to,
                            List<String> groups, List<Address> cc, Map<String, Object> data) { }
}
