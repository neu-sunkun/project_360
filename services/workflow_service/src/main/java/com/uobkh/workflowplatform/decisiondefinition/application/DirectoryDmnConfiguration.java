package com.uobkh.workflowplatform.decisiondefinition.application;

import org.flowable.dmn.spring.SpringDmnEngineConfiguration;
import org.flowable.spring.boot.EngineConfigurationConfigurer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DirectoryDmnConfiguration {
    @Bean
    EngineConfigurationConfigurer<SpringDmnEngineConfiguration> directoryRuleExecutorConfigurer(
            ObjectProvider<DecisionUserOutputs> userOutputs) {
        return configuration -> configuration.setRuleEngineExecutor(new DirectoryRuleEngineExecutor(configuration, userOutputs));
    }
}
