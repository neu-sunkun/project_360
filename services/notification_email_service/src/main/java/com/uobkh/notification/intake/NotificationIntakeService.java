package com.uobkh.notification.intake;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.intake.NotificationDtos.AcceptResult;
import com.uobkh.notification.intake.NotificationDtos.IntakeChannel;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import com.uobkh.notification.intake.NotificationRepository.NewDelivery;
import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import com.uobkh.notification.recipient.RecipientGroupService;
import com.uobkh.notification.recipient.RecipientPolicy;
import com.uobkh.notification.template.TemplateDtos.RenderedMessage;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import com.uobkh.notification.template.TemplateRenderer;
import com.uobkh.notification.template.TemplateService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Accepts a send command from either intake channel. In one transaction it checks idempotency, resolves the
 * template and recipients, renders one message per recipient and stores one delivery row per recipient, with its
 * CC and BCC copies. Nothing is sent here: the dispatcher delivers the stored rows, so a committed command is
 * never lost.
 */
@Service
public class NotificationIntakeService {
    private final NotificationRepository repository;
    private final TemplateService templates;
    private final TemplateRenderer renderer;
    private final RecipientGroupService groups;
    private final RecipientPolicy policy;
    private final NotificationQueryService queries;
    private final Clock clock;

    public NotificationIntakeService(NotificationRepository repository, TemplateService templates,
                                     TemplateRenderer renderer, RecipientGroupService groups, RecipientPolicy policy,
                                     NotificationQueryService queries, Clock clock) {
        this.repository = repository;
        this.templates = templates;
        this.renderer = renderer;
        this.groups = groups;
        this.policy = policy;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional
    public AcceptResult accept(NotificationCommand command, IntakeChannel channel, String actor) {
        String hash = RequestHash.of(command);
        AcceptResult existing = existing(command.notificationId(), hash);
        if (existing != null) return existing;

        TemplateVersionResponse template = templates.resolve(command.template().key(), command.template().version());
        Map<String, ResolvedRecipient> recipients = resolveRecipients(command);
        List<ResolvedCopy> copies = resolveCopies(command, recipients.keySet());
        Instant now = clock.instant();

        Optional<Long> inserted = repository.insertIfAbsent(command.notificationId(), hash, channel,
                command.correlation(), template.key(), template.version(), actor, now);
        if (inserted.isEmpty()) {
            // A concurrent request with the same notificationId committed first.
            return existing(command.notificationId(), hash);
        }
        long notificationRef = inserted.get();

        recipients.values().forEach(recipient -> {
            RenderedMessage message = renderer.render(template, model(command.data(), recipient));
            boolean allowed = policy.allows(recipient.email());
            long deliveryRef = repository.insertDelivery(new NewDelivery(notificationRef, template.channel(),
                    recipient.email(), recipient.name(), recipient.source(), message,
                    allowed ? "PENDING" : "SUPPRESSED", allowed ? now : null,
                    allowed ? null : "Recipient is not on this environment's delivery allowlist"), now);
            // A suppressed email is never sent, so none of its copies are either.
            copies.forEach(copy -> repository.insertCopy(deliveryRef, copy.kind(), copy.email(), copy.name(),
                    allowed && copy.allowed() ? "PENDING" : "SUPPRESSED"));
        });
        return new AcceptResult(queries.get(command.notificationId()), true);
    }

    private AcceptResult existing(String notificationId, String hash) {
        Optional<String> stored = repository.findRequestHash(notificationId);
        if (stored.isEmpty()) return null;
        if (!stored.get().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "notificationId " + notificationId + " was already used for a different request");
        }
        return new AcceptResult(queries.get(notificationId), false);
    }

    /** Explicit recipients first, then group members; duplicates keep their first source. */
    private Map<String, ResolvedRecipient> resolveRecipients(NotificationCommand command) {
        Map<String, ResolvedRecipient> resolved = new LinkedHashMap<>();
        command.recipients().to().forEach(recipient -> add(resolved, recipient, "explicit"));
        command.recipients().groups().forEach(group ->
                groups.resolve(group).forEach(member -> add(resolved, member, "group:" + group)));
        if (resolved.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "NO_RECIPIENTS",
                    "The request resolves to no recipients");
        }
        return resolved;
    }

    private void add(Map<String, ResolvedRecipient> resolved, Recipient recipient, String source) {
        String email = RecipientGroupService.normalize(recipient.email());
        resolved.putIfAbsent(email, new ResolvedRecipient(email, recipient.name(), source));
    }

    /**
     * CC then BCC copies for every email. An address gets at most one copy: a primary recipient gets none, and an
     * address in both lists is copied as CC.
     */
    private List<ResolvedCopy> resolveCopies(NotificationCommand command, Set<String> primary) {
        Map<String, ResolvedCopy> copies = new LinkedHashMap<>();
        command.recipients().cc().forEach(recipient -> addCopy(copies, primary, "CC", recipient));
        command.recipients().bcc().forEach(recipient -> addCopy(copies, primary, "BCC", recipient));
        return List.copyOf(copies.values());
    }

    private void addCopy(Map<String, ResolvedCopy> copies, Set<String> primary, String kind, Recipient recipient) {
        String email = RecipientGroupService.normalize(recipient.email());
        if (primary.contains(email)) return;
        copies.putIfAbsent(email, new ResolvedCopy(kind, email, recipient.name(), policy.allows(email)));
    }

    private Map<String, Object> model(Map<String, Object> data, ResolvedRecipient recipient) {
        Map<String, Object> model = new HashMap<>(data);
        model.put("recipient", Map.of("email", recipient.email(), "name", recipient.name() == null ? "" : recipient.name()));
        return model;
    }

    private record ResolvedRecipient(String email, String name, String source) { }

    private record ResolvedCopy(String kind, String email, String name, boolean allowed) { }
}
