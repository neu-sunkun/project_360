package com.uobkh.notification.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.auth.StsAssumeRoleCredentialsProvider;

import java.time.Duration;

/**
 * The SES client for {@code notification.delivery.transport=SES}. Region ({@code AWS_REGION}) and the pod's own
 * credentials come from the AWS default chains: on EKS and ROSA that is the web identity token of the pod's IAM
 * role, so no keys are configured anywhere.
 *
 * <p>When the sending identity lives in another account, {@code SES_ROLE_ARN} names a role there: the pod's
 * credentials are used only to assume it, and SES is called with that role's temporary credentials, which the
 * provider refreshes before they expire. Timeouts match the SMTP ones in {@code application.yml}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "notification.delivery.transport", havingValue = "SES")
class SesConfiguration {
    static final String ROLE_SESSION_NAME = "notification-send";

    @Bean
    StsClient stsClient() {
        return StsClient.builder().httpClientBuilder(httpClient()).build();
    }

    @Bean
    SesV2Client sesClient(NotificationProperties properties, StsClient sts) {
        return SesV2Client.builder()
                .credentialsProvider(credentials(properties.delivery().sesRoleArn(), sts))
                .httpClientBuilder(httpClient())
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(30)))
                .build();
    }

    static AwsCredentialsProvider credentials(String roleArn, StsClient sts) {
        if (roleArn == null || roleArn.isBlank()) return DefaultCredentialsProvider.builder().build();
        return StsAssumeRoleCredentialsProvider.builder()
                .stsClient(sts)
                .refreshRequest(request -> request.roleArn(roleArn.strip()).roleSessionName(ROLE_SESSION_NAME))
                .build();
    }

    private static UrlConnectionHttpClient.Builder httpClient() {
        return UrlConnectionHttpClient.builder()
                .connectionTimeout(Duration.ofSeconds(5))
                .socketTimeout(Duration.ofSeconds(10));
    }
}
