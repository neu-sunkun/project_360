package com.uobkh.notification.intake;

import com.uobkh.notification.messaging.ProducerIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Bounded status-only contract for producing applications; excludes addresses, bodies and SMTP errors. */
@Service
public class NotificationOutcomeService {
    private final NotificationOutcomeRepository repository;
    private final ProducerIdentity identity;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    public NotificationOutcomeService(NotificationOutcomeRepository repository, ProducerIdentity identity, com.fasterxml.jackson.databind.ObjectMapper json) {
        this.repository = repository; this.identity = identity; this.json = json;
    }

    @Transactional(readOnly = true)
    public List<Outcome> get(List<String> notificationIds) {
        List<String> ids = notificationIds.stream().distinct().toList();
        if (ids.isEmpty()) return List.of();
        var snapshot = repository.find(ids);
        var intake = group(snapshot.intake());
        Map<String, List<Map<String, Object>>> byDelivery = group(snapshot.deliveries()), byLetter = group(snapshot.legacy());
        var outcomes = new ArrayList<Outcome>();
        for (String id : ids) {
            var rows = byDelivery.getOrDefault(id, List.of());
            var dead = byLetter.getOrDefault(id, List.of()).stream().filter(row -> {
                String producer = identity.producerKey((String) row.get("original_user"));
                return producer != null && producer.equals(row.get("source")) && id.startsWith(producer + ":");
            }).toList();
            boolean legacyFailure = dead.stream().anyMatch(row -> !"ACCEPTED".equals(row.get("status")) && !acceptedLegacy(row, rows));
            var intakeRows = intake.getOrDefault(id, List.of()).stream()
                    .filter(row -> id.startsWith(row.get("source") + ":")).toList();
            // A conflicting reuse of an already accepted ID cannot poison its authoritative delivery outcome.
            boolean rejected = rows.isEmpty() && intakeRows.stream().anyMatch(row -> "REJECTED".equals(row.get("status")));
            boolean inProgress = rows.stream().anyMatch(row -> List.of("PENDING", "SENDING").contains(row.get("status")));
            boolean failedDelivery = rows.stream().anyMatch(row -> "FAILED".equals(row.get("status")) ||
                    (!List.of("SENT", "SUPPRESSED").contains(row.get("status")) && row.get("last_error") != null));
            boolean settled = !legacyFailure && !rows.isEmpty() && rows.stream().allMatch(row -> List.of("SENT", "SUPPRESSED").contains(row.get("status")));
            boolean failed = legacyFailure || rejected || failedDelivery || (!dead.isEmpty() && !settled);
            String state = legacyFailure ? "DLQ" : rejected ? "REJECTED" : settled ? rows.stream().anyMatch(row -> "SENT".equals(row.get("status"))) ? "SENT" : "SUPPRESSED"
                    : failed ? inProgress ? "RETRYING" : "FAILED" : "PENDING";
            // Only safe status/attempt/time values form the idempotent observation key.
            String observation = rows.stream().map(row -> row.get("status") + ":" + row.get("attempts") + ":" + row.get("updated_at")).toList()
                    + "|" + dead.stream().map(row -> row.get("status") + ":" + row.get("capture_count") + ":" + row.get("replay_count") + ":" + row.get("last_seen_at")).toList()
                    + "|" + intakeRows.stream().map(row -> row.get("status") + ":" + row.get("updated_at")).toList();
            outcomes.add(new Outcome(id, state, failed, settled, "NOTIFICATION_DELIVERY", hash(observation)));
        }
        return List.copyOf(outcomes);
    }

    private boolean acceptedLegacy(Map<String, Object> record, List<Map<String, Object>> deliveries) {
        if (deliveries.isEmpty()) return false;
        try {
            var command = json.readValue((byte[]) record.get("body"), NotificationDtos.NotificationCommand.class);
            return RequestHash.of(command).equals(deliveries.getFirst().get("request_hash"));
        } catch (Exception unavailable) {
            return false; // Unknown historical data is never proof of successful intake.
        }
    }

    private static Map<String, List<Map<String, Object>>> group(List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> result = new HashMap<>();
        rows.forEach(row -> result.computeIfAbsent((String) row.get("notification_id"), ignored -> new ArrayList<>()).add(row));
        return result;
    }
    private static String hash(String value) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    public record Outcome(String notificationId, String status, boolean failed, boolean settled, String recoveryAction, String observation) { }
}
