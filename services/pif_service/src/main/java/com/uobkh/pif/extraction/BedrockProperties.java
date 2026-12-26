package com.uobkh.pif.extraction;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Locale;

/** Shared by the normal service and the loopback test runner. The API key is never a configuration field. */
@ConfigurationProperties("pif.bedrock")
public record BedrockProperties(@DefaultValue("ap-southeast-1") String region,
                                @DefaultValue(DEFAULT_MODEL) String model,
                                @DefaultValue("false") boolean enabled) {
    /**
     * PIF's application inference profile: every Converse call names it instead of a model ID, so Bedrock bills the
     * calls under the profile's cost allocation tags. The caller's IAM role needs bedrock:InvokeModel on this ARN and
     * on the foundation model in each Region the profile routes to.
     */
    public static final String DEFAULT_MODEL =
            "arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck";

    public BedrockProperties {
        // An inference profile ARN is regional: the client must sign for, and call, the Region it lives in.
        if (model != null && model.startsWith("arn:")) {
            String[] parts = model.split(":", 6);
            if (parts.length < 6 || !parts[3].equalsIgnoreCase(region == null ? "" : region.strip())) {
                throw new IllegalArgumentException("PIF_BEDROCK_MODEL is an ARN in Region "
                        + (parts.length > 3 ? parts[3] : "?") + " but PIF_BEDROCK_REGION is " + region
                        + "; set them to the same Region.");
            }
            region = parts[3].toLowerCase(Locale.ROOT);
        }
    }
}
