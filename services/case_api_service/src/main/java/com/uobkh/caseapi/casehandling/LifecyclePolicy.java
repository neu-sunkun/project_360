package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.stream.Collectors;

/** Request-type/version-owned business lifecycle; absent or malformed policy fails closed to safe defaults. */
record LifecyclePolicy(Set<String> allowed, Set<String> terminal, String completion, String approval, String inProgress) {
    static LifecyclePolicy from(JsonNode json) {
        Set<String> all = values(json, "allowed");
        Set<String> finals = values(json, "terminal");
        String done = json == null || json.path("completion").isMissingNode() ? "COMPLETED" : json.path("completion").asText("");
        String approval = json == null ? "PENDING_APPROVAL" : json.path("approval").asText("PENDING_APPROVAL");
        String inProgress = json == null ? "IN_PROGRESS" : json.path("inProgress").asText("IN_PROGRESS");
        if (all.isEmpty() || finals.isEmpty() || done.isBlank() || !all.containsAll(finals) || !all.contains(done)
                || !all.contains(approval) || !all.contains(inProgress))
            return defaults();
        return new LifecyclePolicy(all, finals, done, approval, inProgress);
    }
    static LifecyclePolicy defaults() {
        return new LifecyclePolicy(Set.of("SUBMITTED", "PENDING_APPROVAL", "APPROVED", "PENDING_CLIENT_RESPONSE",
                "PROCESSING", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED", "RETURNED"),
                Set.of("COMPLETED", "REJECTED", "CANCELLED"), "COMPLETED", "PENDING_APPROVAL", "IN_PROGRESS");
    }
    private static Set<String> values(JsonNode json, String field) {
        if (json == null || !json.path(field).isArray()) return Set.of();
        return java.util.stream.StreamSupport.stream(json.path(field).spliterator(), false)
                .map(JsonNode::asText).map(String::strip).filter(v -> v.matches("[A-Z][A-Z0-9_]{1,39}"))
                .collect(Collectors.toUnmodifiableSet());
    }
}
