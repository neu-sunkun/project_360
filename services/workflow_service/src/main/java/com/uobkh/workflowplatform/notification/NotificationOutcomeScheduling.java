package com.uobkh.workflowplatform.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Delivery HTTP polling must not delay the existing outbox/job reconcilers. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="notification-service.outcomes.enabled", havingValue="true", matchIfMissing=true)
class NotificationOutcomeScheduling {
    // Keep Boot's applicationTaskExecutor and default taskScheduler auto-configuration.
    @Bean(defaultCandidate=false)
    ThreadPoolTaskScheduler notificationOutcomeScheduler() { return scheduler("notification-outcomes-"); }

    private static ThreadPoolTaskScheduler scheduler(String prefix) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix(prefix);
        return scheduler;
    }
}
