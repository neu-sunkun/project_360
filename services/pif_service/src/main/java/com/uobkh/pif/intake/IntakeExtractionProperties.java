package com.uobkh.pif.intake;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Bedrock extraction for mailbox intake ({@link IntakeExtractionRunner}). The prompt and contract are the ones saved
 * from the Bedrock test pages (built-in until saved); thinking and effort are blank for the model's default.
 */
@ConfigurationProperties("pif.extraction")
public record IntakeExtractionProperties(
        // Bedrock calls in flight per replica; each waits without holding a thread. Mind the model's quota.
        @DefaultValue("3") int concurrency,
        // Longer than the Bedrock client's 180s call timeout: a RUNNING email past it lost its replica.
        @DefaultValue("5m") Duration lease,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("") String thinking,
        @DefaultValue("") String effort
) { }
