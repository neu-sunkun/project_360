package com.uobkh.workflowplatform.expressionsandbox;

import java.util.ArrayList;
import java.util.HashMap;
import org.flowable.dmn.spring.SpringDmnEngineConfiguration;
import org.flowable.spring.boot.EngineConfigurationConfigurer;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ExpressionSandboxConfiguration {
    @Bean
    ProcessEngineConfigurationConfigurer processExpressionSandbox(BeanFactory beans) {
        return configuration -> {
            var manager = SandboxExpressions.process(beans::getBean);
            manager.setExpressionCache(configuration.isExpressionCacheEnabled()
                    ? new org.flowable.common.engine.impl.persistence.deploy.DefaultDeploymentCache<>(configuration.getExpressionCacheSize()) : null);
            manager.setExpressionTextLengthCacheLimit(configuration.getExpressionTextLengthCacheLimit());
            configuration.setExpressionManager(manager);
            // Native form templates use a separate, unrestricted JUEL scripting engine.
            configuration.setFormEngines(new HashMap<>());
            var handlers = configuration.getPreBpmnParseHandlers() == null
                    ? new ArrayList<org.flowable.engine.parse.BpmnParseHandler>()
                    : new ArrayList<>(configuration.getPreBpmnParseHandlers());
            handlers.add(new SandboxBpmnParseHandler());
            configuration.setPreBpmnParseHandlers(handlers);
        };
    }

    @Bean
    EngineConfigurationConfigurer<SpringDmnEngineConfiguration> decisionExpressionSandbox() {
        return configuration -> configuration.setExpressionManager(SandboxExpressions.decision());
    }
}
