package com.uobkh.pif.archive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("pif.email-archive")
public record EmailArchiveProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String bucket,
        @DefaultValue("") String region,
        @DefaultValue("pif/inbound") String prefix,
        @DefaultValue("") String expectedBucketOwner,
        @DefaultValue("") String kmsKeyId,
        @DefaultValue("false") boolean retainDatabaseCopy,
        @DefaultValue("5") int batchSize,
        @DefaultValue("2m") Duration lease,
        @DefaultValue("1m") Duration retryDelay,
        @DefaultValue("20s") Duration apiCallTimeout) {

    public void validate() {
        if (!enabled) return;
        if (!bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]"))
            throw new IllegalArgumentException("PIF email archive bucket is required and must be a bucket name");
        if (!region.matches("[a-z]{2}(?:-[a-z]+)+-[0-9]+"))
            throw new IllegalArgumentException("PIF email archive region is required");
        if (!prefix.matches("[a-zA-Z0-9][a-zA-Z0-9/_-]{0,179}") || prefix.contains("//") || prefix.endsWith("/"))
            throw new IllegalArgumentException("PIF email archive prefix must be a nonempty relative path without a trailing slash");
        if (!expectedBucketOwner.isBlank() && !expectedBucketOwner.matches("[0-9]{12}"))
            throw new IllegalArgumentException("PIF email archive expected owner must be an AWS account ID");
        if (batchSize < 1 || batchSize > 20 || apiCallTimeout.isNegative() || apiCallTimeout.isZero()
                || apiCallTimeout.compareTo(Duration.ofMinutes(1)) > 0
                || lease.compareTo(apiCallTimeout.multipliedBy(2).plusSeconds(5)) <= 0
                || retryDelay.isZero() || retryDelay.isNegative())
            throw new IllegalArgumentException("Invalid PIF email archive worker timing or batch size");
    }
}
