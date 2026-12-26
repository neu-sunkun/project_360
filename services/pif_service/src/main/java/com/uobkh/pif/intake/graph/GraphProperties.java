package com.uobkh.pif.intake.graph;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * The order mailbox in Microsoft 365, read through Microsoft Graph with app-only access (client credentials). Used
 * when {@code pif.intake.provider=GRAPH}. The app needs only {@code Mail.Read}, limited to this mailbox by an Exchange
 * application access policy; nothing in the mailbox is changed. The tenant id is also the one internal mail must be
 * stamped with ({@code X-MS-Exchange-CrossTenant-Id}, see SenderCheck).
 */
@ConfigurationProperties("pif.graph")
public record GraphProperties(
        @DefaultValue("") String tenantId,
        @DefaultValue("") String clientId,
        // File holding the app registration's client secret (a mounted Secret), never the secret itself.
        @DefaultValue("") String clientSecretFile,
        // The order mailbox's user id or address.
        @DefaultValue("") String mailbox,
        // Public HTTPS URL Graph posts change notifications to (through the gateway). Blank: no subscription, the
        // delta poll alone finds new mail (EKS dev, where Graph cannot reach the gateway).
        @DefaultValue("") String webhookUrl,
        @DefaultValue("") String lifecycleUrl,
        // File holding the secret clientState Graph echoes in every notification.
        @DefaultValue("") String clientStateFile,
        @DefaultValue("5m") Duration deltaInterval,
        @DefaultValue("2s") Duration fetchInterval,
        @DefaultValue("10") int fetchBatch,
        @DefaultValue("5") int maxAttempts,
        // Longer than a fetch plus the directory call: a RUNNING event past it lost its replica.
        @DefaultValue("2m") Duration lease,
        // Well under Graph's maximum for message subscriptions; renewed a day before it runs out.
        @DefaultValue("4230m") Duration subscriptionLifetime,
        @DefaultValue("https://graph.microsoft.com/v1.0") String graphUrl,
        @DefaultValue("https://login.microsoftonline.com") String loginUrl,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout
) {
    /** The startup check for a GRAPH intake: every required value present and the endpoints HTTPS. */
    public void requireComplete() {
        if (!tenantId.matches("[0-9a-fA-F-]{36}")) throw new IllegalStateException("pif.graph.tenant-id must be the tenant's GUID");
        if (clientId.isBlank() || mailbox.isBlank()) throw new IllegalStateException("pif.graph.client-id and mailbox are required");
        if (!Files.isReadable(Path.of(clientSecretFile))) throw new IllegalStateException("pif.graph.client-secret-file is not readable");
        if (!graphUrl.startsWith("https://") || !loginUrl.startsWith("https://")) {
            throw new IllegalStateException("Graph and login URLs must be HTTPS");
        }
        if (subscribes()) {
            if (!webhookUrl.startsWith("https://") || !lifecycleUrl.startsWith("https://")) {
                throw new IllegalStateException("pif.graph.webhook-url and lifecycle-url must be public HTTPS URLs");
            }
            if (!Files.isReadable(Path.of(clientStateFile))) throw new IllegalStateException("pif.graph.client-state-file is not readable");
        }
    }

    /** Whether to keep a change-notification subscription; without one the delta poll finds new mail. */
    public boolean subscribes() {
        return !webhookUrl.isBlank();
    }
}
