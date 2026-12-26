package com.uobkh.notification.config;

import com.uobkh.notification.delivery.SesEventPoller;
import com.uobkh.notification.delivery.SesEventRecorder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/**
 * The SES event queue, when {@code SES_EVENTS_QUEUE_URL} is set. The queue is in this service's own account, so the
 * client uses the pod's own IAM role (default chain, {@code AWS_REGION}), not the SES role that sending assumes.
 * The socket timeout outlasts the 20-second long poll.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("!'${notification.delivery.ses-events-queue-url:}'.isBlank()")
class SesEventsConfiguration {
    @Bean(destroyMethod = "close")
    SqsClient sesEventsQueue() {
        return SqsClient.builder()
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(30)))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(40)))
                .build();
    }

    @Bean
    SesEventPoller sesEventPoller(SqsClient sesEventsQueue, NotificationProperties properties,
                                  SesEventRecorder recorder, JsonMapper json) {
        return new SesEventPoller(sesEventsQueue, properties.delivery().sesEventsQueueUrl().strip(), recorder, json);
    }
}
