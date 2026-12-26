package com.uobkh.workflowplatform.workflowdefinition.application;

import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.validation.ValidationError;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import java.io.StringReader;
import java.util.List;

@Component
public class FlowableWorkflowAdapter {

    private final RepositoryService repositoryService;

    public FlowableWorkflowAdapter(RepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }

    public List<ValidationError> validate(String bpmnXml) {
        try {
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            BpmnModel model = new BpmnXMLConverter().convertToBpmnModel(
                    factory.createXMLStreamReader(new StringReader(bpmnXml)));
            return repositoryService.validateProcess(model);
        } catch (Exception exception) {
            throw WorkflowExceptions.validation("Flowable could not parse BPMN: " + exception.getMessage());
        }
    }

    public DeploymentResult deploy(String workflowKey, int version, String bpmnXml) {
        String resourceName = workflowKey + "-v" + version + ".bpmn20.xml";
        Deployment deployment = repositoryService.createDeployment()
                .key(workflowKey + ":" + version)
                .name(workflowKey + " version " + version)
                .addString(resourceName, bpmnXml)
                .deploy();
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .deploymentId(deployment.getId())
                .singleResult();
        if (definition == null) {
            repositoryService.deleteDeployment(deployment.getId(), true);
            throw WorkflowExceptions.validation("Flowable deployment contained no executable process");
        }
        return new DeploymentResult(deployment.getId(), definition.getId());
    }

    public record DeploymentResult(String deploymentId, String processDefinitionId) {
    }
}

