package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.flowable.dmn.api.*;
import org.flowable.dmn.xml.converter.DmnXMLConverter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import java.io.StringReader;
import java.util.Map;

@Component
public class FlowableDecisionAdapter {
    private final DecisionUserOutputs userOutputs;
    private final DmnRepositoryService repositoryService;
    private final DmnDecisionService decisionService;

    public FlowableDecisionAdapter(DmnRepositoryService repositoryService, DmnDecisionService decisionService, DecisionUserOutputs userOutputs) {
        this.userOutputs = userOutputs;
        this.repositoryService = repositoryService;
        this.decisionService = decisionService;
    }

    public void validate(String xml) {
        try {
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            var model = new DmnXMLConverter().convertToDmnModel(factory.createXMLStreamReader(new StringReader(xml)));
            if (model.getDecisions().size() != 1) throw new IllegalArgumentException("DMN must contain exactly one decision");
        } catch (Exception exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DECISION_VALIDATION_FAILED",
                    "Flowable could not parse DMN: " + exception.getMessage());
        }
    }

    public DeploymentResult deploy(String logicalKey, int version, PreparedDmn prepared) {
        String resourceName = logicalKey + "-v" + version + ".dmn";
        DmnDeployment deployment = repositoryService.createDeployment()
                .name(logicalKey + " version " + version)
                .addString(resourceName, prepared.executableXml()).deploy();
        DmnDecision decision = repositoryService.createDecisionQuery().deploymentId(deployment.getId()).singleResult();
        if (decision == null) {
            repositoryService.deleteDeployment(deployment.getId());
            throw new ApiException(HttpStatus.BAD_REQUEST, "DECISION_VALIDATION_FAILED", "DMN deployment contained no decision");
        }
        return new DeploymentResult(deployment.getId(), decision.getId(), decision.getKey());
    }

    public Map<String, Object> evaluate(String executableKey, Map<String, Object> variables) {
        return userOutputs.enrich(executableKey, decisionService.createExecuteDecisionBuilder().decisionKey(executableKey)
                .variables(variables).executeDecisionWithSingleResult());
    }

    public record DeploymentResult(String deploymentId, String decisionId, String decisionKey) { }
}
