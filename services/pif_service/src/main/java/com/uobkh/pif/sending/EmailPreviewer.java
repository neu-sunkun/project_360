package com.uobkh.pif.sending;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.MustacheException;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.sending.EmailPlanner.Address;
import com.uobkh.pif.sending.EmailPlanner.EmailPlan;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders an order's emails the way the Notification Service will: the same template versions, the same jmustache
 * settings (HTML escaped only in the HTML body, a missing value fails), the same recipient model and the same
 * single-line subject. Nothing is saved or sent.
 */
@Component
public class EmailPreviewer {
    private static final int MAX_SUBJECT_LENGTH = 1000;
    private static final int MAX_EXPLICIT_RECIPIENTS = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Mustache.Compiler plain = Mustache.compiler().escapeHTML(false);
    private final Mustache.Compiler html = Mustache.compiler().escapeHTML(true);
    private final EmailPlanner planner;
    private final NotificationClient notifications;

    public EmailPreviewer(EmailPlanner planner, NotificationClient notifications) {
        this.planner = planner;
        this.notifications = notifications;
    }

    public Preview preview(PifOrder order) {
        return prepare(order, false).preview();
    }

    /** Materializes the recipients and content that can be approved together. */
    public Prepared prepare(PifOrder order) {
        return prepare(order, true);
    }

    private Prepared prepare(PifOrder order, boolean forApproval) {
        List<RenderedEmail> emails = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        Map<String, Integer> versions = new LinkedHashMap<>();
        List<EmailPlan> plans = new ArrayList<>();
        Map<String, List<NotificationClient.Address>> groups = new HashMap<>();
        for (EmailPlan plan : planner.orderEmails(order)) {
            try {
                int version = versions.computeIfAbsent(plan.templateKey(), notifications::latestVersion);
                if (version < 1) {
                    problems.add(new Problem(plan.kind(), plan.accountNumber(),
                            "Template " + plan.templateKey() + " does not exist in the Notification Service"));
                    continue;
                }
                NotificationClient.TemplateVersion template = notifications.template(plan.templateKey(), version);
                EmailPlan resolved = resolveRecipients(plan, groups);
                List<Address> to = resolved.to();
                if (to.isEmpty()) {
                    problems.add(new Problem(plan.kind(), plan.accountNumber(), "The email has no recipient"));
                    continue;
                }
                if (forApproval && to.size() > MAX_EXPLICIT_RECIPIENTS) {
                    problems.add(new Problem(plan.kind(), plan.accountNumber(), "The email has too many recipients"));
                    continue;
                }
                var subject = plain.compile(template.subject());
                var body = plain.compile(template.textBody());
                var htmlBody = template.htmlBody() == null ? null : html.compile(template.htmlBody());
                List<RenderedEmail> rendered = new ArrayList<>();
                for (Address recipient : forApproval ? to : List.of(to.getFirst())) {
                    Map<String, Object> model = new HashMap<>(plan.data());
                    model.put("recipient", Map.of("email", recipient.email(), "name", recipient.name()));
                    rendered.add(new RenderedEmail(plan.kind(), plan.accountNumber(), plan.templateKey(), version,
                            forApproval ? List.of(recipient) : to, resolved.cc(), singleLine(subject.execute(model)),
                            body.execute(model), htmlBody == null ? null : htmlBody.execute(model)));
                }
                emails.addAll(rendered);
                plans.add(resolved);
            } catch (MustacheException exception) {
                problems.add(new Problem(plan.kind(), plan.accountNumber(),
                        "Template " + plan.templateKey() + " cannot be rendered for this order: "
                                + exception.getMessage()));
            } catch (RestClientException exception) {
                problems.add(new Problem(plan.kind(), plan.accountNumber(),
                        "The Notification Service could not be reached to render " + plan.templateKey()));
            }
        }
        String token = forApproval && problems.isEmpty() && !emails.isEmpty() ? approvalToken(order, emails) : null;
        return new Prepared(new Preview(emails, problems, versions, token), List.copyOf(plans));
    }

    private EmailPlan resolveRecipients(EmailPlan plan, Map<String, List<NotificationClient.Address>> groups) {
        Map<String, Address> primary = new LinkedHashMap<>();
        plan.to().forEach(address -> addAddress(primary, address));
        for (String group : plan.groups()) {
            groups.computeIfAbsent(group, notifications::groupMembers)
                    .forEach(member -> addAddress(primary, new Address(member.email(), member.name())));
        }
        Map<String, Address> copies = new LinkedHashMap<>();
        plan.cc().forEach(address -> addAddress(copies, address));
        copies.keySet().removeAll(primary.keySet());
        return new EmailPlan(plan.kind(), plan.accountNumber(), plan.templateKey(), List.copyOf(primary.values()),
                List.of(), List.copyOf(copies.values()), plan.data());
    }

    private static void addAddress(Map<String, Address> addresses, Address address) {
        if (address.email() == null || address.email().isBlank()) return;
        String email = address.email().strip().toLowerCase(Locale.ROOT);
        String name = address.name() == null || address.name().isBlank() ? "" : address.name();
        addresses.putIfAbsent(email, new Address(email, name));
    }

    private static String approvalToken(PifOrder order, List<RenderedEmail> emails) {
        try {
            byte[] content = JSON.writeValueAsBytes(List.of(order.id(), order.version(), emails));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static String singleLine(String value) {
        String collapsed = value.replaceAll("[\\r\\n]+", " ").strip();
        return collapsed.length() > MAX_SUBJECT_LENGTH ? collapsed.substring(0, MAX_SUBJECT_LENGTH) : collapsed;
    }

    public record RenderedEmail(EmailPlanner.Kind kind, String accountNumber, String templateKey, int templateVersion,
                                List<Address> to, List<Address> cc, String subject, String textBody,
                                String htmlBody) { }

    public record Problem(EmailPlanner.Kind kind, String accountNumber, String message) { }

    /** {@code templateVersions} are the versions rendered, for the client to send back with Submit. */
    public record Preview(List<RenderedEmail> emails, List<Problem> problems, Map<String, Integer> templateVersions,
                          String approvalToken) {
        public Preview {
            templateVersions = new LinkedHashMap<>(templateVersions);
        }
    }

    public record Prepared(Preview preview, List<EmailPlan> plans) { }
}
