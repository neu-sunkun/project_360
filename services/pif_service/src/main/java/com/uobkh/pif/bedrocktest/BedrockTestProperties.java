package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.BedrockProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * The temporary Bedrock test endpoint (BedrockTestController). Off unless explicitly enabled; EKS dev only.
 * Delete this package when Graph intake replaces it.
 */
@ConfigurationProperties("pif.bedrock-test")
public record BedrockTestProperties(
        @DefaultValue("false") boolean enabled,
        // RBAC roles, as the gateway resolved them, that may use it.
        @DefaultValue("superadmin") List<String> allowedRoles,
        @DefaultValue("tr.test@example.com") String defaultSender,
        // The only Bedrock model IDs or inference profile ARNs the screens may choose, in dropdown order; the first is
        // the default. Each must be allowed by the pod's IAM role and in pif.bedrock.region.
        List<Model> models
) {
    public record Model(String id, String label) { }

    public BedrockTestProperties {
        if (models == null || models.isEmpty()) {
            // Only PIF's application inference profile, so test traffic is billed under its cost allocation tags.
            models = List.of(new Model(BedrockProperties.DEFAULT_MODEL, "PIF inference profile (Singapore)"));
        }
    }
}
