package com.uobkh.workflowplatform.externaltask;

import org.flowable.common.engine.impl.interceptor.CommandContext;
import org.flowable.job.service.JobHandler;
import org.flowable.job.service.impl.persistence.entity.JobEntity;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.flowable.variable.api.delegate.VariableScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.UUID;

/**
 * Registers the {@link ExternalTaskRedispatch#TYPE} job handler. When an operator retries the dead-letter job a FAILED
 * result left, the handler queues the same request (same requestId) for publication again, in the job's transaction.
 */
@Configuration
public class ExternalTaskRedispatchConfiguration {
    @Bean
    ProcessEngineConfigurationConfigurer externalTaskRedispatchConfigurer(ObjectProvider<ExternalTaskOutboxRepository> outbox) {
        return config -> {
            var handlers = config.getCustomJobHandlers() == null
                    ? new ArrayList<JobHandler>() : new ArrayList<>(config.getCustomJobHandlers());
            handlers.add(new Handler(outbox));
            config.setCustomJobHandlers(handlers);
        };
    }

    private record Handler(ObjectProvider<ExternalTaskOutboxRepository> outbox) implements JobHandler {
        @Override
        public String getType() {
            return ExternalTaskRedispatch.TYPE;
        }

        @Override
        public void execute(JobEntity job, String requestId, VariableScope variableScope, CommandContext commandContext) {
            if (!outbox.getObject().requeue(UUID.fromString(requestId))) {
                throw new IllegalStateException("External task request " + requestId + " is no longer in the outbox");
            }
        }
    }
}
