package com.uobkh.workflowplatform.notification;

import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.IncidentInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;

/** Keeps application errors visible after Flowable finishes, without changing engine state or sending email. */
@Component
@ConditionalOnProperty(name="notification-service.outcomes.enabled", havingValue="true", matchIfMissing=true)
public class NotificationOutcomeReconciler {
    private static final Logger log = LoggerFactory.getLogger(NotificationOutcomeReconciler.class);
    private final JdbcTemplate jdbc;
    private final NotificationOutcomeClient client;
    private final ExecutionContextResolver contexts;
    private final ExecutionIncidentService incidents;
    private final Clock clock;
    private final TransactionTemplate transaction;
    public NotificationOutcomeReconciler(JdbcTemplate jdbc, NotificationOutcomeClient client, ExecutionContextResolver contexts,
                                        ExecutionIncidentService incidents, Clock clock, PlatformTransactionManager transactions) {
        this.jdbc = jdbc; this.client = client; this.contexts = contexts; this.incidents = incidents; this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Scheduled(scheduler="notificationOutcomeScheduler", fixedDelayString="${notification-service.outcomes.delay-ms:15000}", initialDelayString="${notification-service.outcomes.delay-ms:15000}")
    public void reconcile() {
        var rows = jdbc.query("""
                SELECT id,aggregate_id FROM application.notification_outbox
                WHERE status='PUBLISHED' AND (delivery_status IS NULL OR delivery_status NOT IN ('SENT','SUPPRESSED'))
                ORDER BY delivery_checked_at NULLS FIRST,created_at,id LIMIT 100
                """, (rs, row) -> new Watch(rs.getObject(1, UUID.class), rs.getString(2)));
        if (rows.isEmpty()) return;
        java.util.List<NotificationOutcomeClient.Outcome> results;
        try { results = client.get(rows.stream().map(row -> "workflow:" + row.id()).toList()); }
        catch (RuntimeException unavailable) { log.warn("Notification outcomes unavailable; existing workflow errors remain until a later check."); return; }
        var byId = results.stream().collect(java.util.stream.Collectors.toMap(NotificationOutcomeClient.Outcome::notificationId, item -> item));
        for (Watch row : rows) {
            var outcome = byId.get("workflow:" + row.id());
            if (outcome == null) continue; // Missing/unavailable is never proof of delivery success.
            try {
                transaction.executeWithoutResult(ignored -> project(row, outcome));
            } catch (RuntimeException unavailable) {
                log.warn("Could not reconcile notification outcome {}; a later pass will retry.", row.id());
                jdbc.update("UPDATE application.notification_outbox SET delivery_checked_at=? WHERE id=?", Timestamp.from(clock.instant()), row.id());
            }
        }
    }

    private void project(Watch row, NotificationOutcomeClient.Outcome outcome) {
        // Serialize instances and recheck terminal state: a stale failure cannot reopen a settled command.
        var locked = jdbc.query("""
                SELECT delivery_incident_id FROM application.notification_outbox
                WHERE id=? AND status='PUBLISHED' AND (delivery_status IS NULL OR delivery_status NOT IN ('SENT','SUPPRESSED'))
                FOR UPDATE
                """, (rs, index) -> rs.getObject(1, UUID.class), row.id());
        if (locked.isEmpty()) return;
        UUID incidentId = locked.getFirst();
        if (outcome.failed()) {
            var context = contexts.resolve(row.processId());
            String message = "NOTIFICATION_DLQ".equals(outcome.recoveryAction())
                    ? "A notification entered the dead-letter queue. Fix its cause and retry it in Notification DLQ."
                    : "Notification delivery failed. The error remains until delivery succeeds; check Notification Service delivery recovery.";
            if ("RETRYING".equals(outcome.status())) message = "Notification retry is pending. The error remains until email delivery succeeds.";
            incidentId = incidents.record(new IncidentInput(context, null, null, null, "NOTIFICATION", "ERROR",
                    "NOTIFICATION_FAILED_" + row.id(), message, null, "notification-outcome-reconciler", null,
                    "notification:" + row.id() + ":" + hash(outcome.status() + ":" + outcome.observation())));
        } else if (outcome.settled() && incidentId != null) {
            incidents.resolveNotification(incidentId, row.processId(), outcome.status());
        }
        jdbc.update("""
                UPDATE application.notification_outbox SET delivery_status=?,delivery_checked_at=?,delivery_incident_id=?,delivery_recovery_action=?
                WHERE id=? AND (delivery_status IS NULL OR delivery_status NOT IN ('SENT','SUPPRESSED'))
                """, outcome.status(), Timestamp.from(clock.instant()), incidentId, outcome.recoveryAction(), row.id());
    }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private record Watch(UUID id, String processId) { }
}
