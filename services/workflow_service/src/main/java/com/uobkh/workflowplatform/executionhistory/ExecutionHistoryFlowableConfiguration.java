package com.uobkh.workflowplatform.executionhistory;

import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Configuration
public class ExecutionHistoryFlowableConfiguration {

    @Bean
    ProcessEngineConfigurationConfigurer executionIncidentListenerConfigurer(
            ObjectProvider<JobFailureIncidentListener> listenerProvider) {
        return configuration -> {
            FlowableEventListener listener = new LazyJobFailureListener(listenerProvider);
            Map<String, List<FlowableEventListener>> listeners = configuration.getTypedEventListeners() == null
                    ? new HashMap<>() : new HashMap<>(configuration.getTypedEventListeners());
            add(listeners, "JOB_EXECUTION_FAILURE", listener);
            add(listeners, "JOB_EXECUTION_SUCCESS", listener);
            add(listeners, "JOB_MOVED_TO_DEADLETTER", listener);
            configuration.setTypedEventListeners(listeners);
        };
    }

    private record LazyJobFailureListener(ObjectProvider<JobFailureIncidentListener> provider)
            implements FlowableEventListener {

        @Override
        public void onEvent(FlowableEvent event) {
            JobFailureIncidentListener listener = provider.getIfAvailable();
            if (listener != null) listener.onEvent(event);
        }

        @Override
        public boolean isFailOnException() { return false; }

        @Override
        public boolean isFireOnTransactionLifecycleEvent() { return false; }

        @Override
        public String getOnTransaction() { return null; }

        @Override
        public Collection<? extends FlowableEventType> getTypes() { return List.of(); }
    }

    private static void add(Map<String, List<FlowableEventListener>> listeners, String type,
                            FlowableEventListener listener) {
        List<FlowableEventListener> configured = new ArrayList<>(listeners.getOrDefault(type, List.of()));
        configured.add(listener);
        listeners.put(type, configured);
    }
}
