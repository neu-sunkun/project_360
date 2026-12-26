package com.uobkh.pif.bedrocktest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * The temporary PIF batch test (BatchTestController, BatchTestRunner): a .zip of sample order emails, each run
 * through Bedrock and recorded. Off unless explicitly enabled; EKS dev only. The roles and models are the Bedrock
 * test's ({@link BedrockTestProperties}). Delete with this package.
 */
@ConfigurationProperties("pif.batch-test")
public record BatchTestProperties(
        @DefaultValue("false") boolean enabled,
        // Bedrock calls in flight per replica; each waits without holding a thread. Mind the model's quota.
        @DefaultValue("3") int concurrency,
        @DefaultValue("50MB") DataSize maxArchiveSize,
        @DefaultValue("10MB") DataSize maxEmailSize,
        @DefaultValue("500") int maxEmails,
        // Longer than the Bedrock client's 180s call timeout: a RUNNING email past it lost its replica.
        @DefaultValue("5m") Duration lease,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("2000") long pollIntervalMs
) { }
