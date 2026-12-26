package com.uobkh.pif.archive;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "pif.email-archive", name = "enabled", havingValue = "true")
public class EmailArchiveConfiguration {
    @Bean(destroyMethod = "close")
    S3Client emailArchiveS3Client(EmailArchiveProperties settings) {
        settings.validate();
        return S3Client.builder().region(Region.of(settings.region()))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(settings.apiCallTimeout())
                        .apiCallAttemptTimeout(settings.apiCallTimeout()).build())
                .httpClientBuilder(ApacheHttpClient.builder().maxConnections(2)
                        .connectionTimeout(Duration.ofSeconds(5))
                        .connectionAcquisitionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(settings.apiCallTimeout()))
                .build();
    }
}
