package com.uobkh.notification.config;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.auth.StsAssumeRoleCredentialsProvider;

import static org.assertj.core.api.Assertions.assertThat;

class SesConfigurationTest {
    @Test
    void aConfiguredRoleIsAssumedBeforeCallingSes() {
        try (StsClient sts = StsClient.builder().region(Region.AP_SOUTHEAST_1).build()) {
            assertThat(SesConfiguration.credentials("arn:aws:iam::111122223333:role/ses-sender", sts))
                    .isInstanceOf(StsAssumeRoleCredentialsProvider.class);
        }
    }

    @Test
    void withoutARoleThePodsOwnCredentialsAreUsed() {
        assertThat(SesConfiguration.credentials(" ", null)).isInstanceOf(DefaultCredentialsProvider.class);
    }
}
