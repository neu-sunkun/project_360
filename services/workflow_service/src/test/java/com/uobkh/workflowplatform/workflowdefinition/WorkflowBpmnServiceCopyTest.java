package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowBpmnServiceCopyTest {

    @Test
    void replacesTheProcessIdentityAndDiagramReferencesWithoutChangingNodeIds() {
        WorkflowBpmnService service = new WorkflowBpmnService(null, null, null);
        String source = """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                  targetNamespace="copy-test">
                  <bpmn:process id="sourceProcess" name="Source" isExecutable="true">
                    <bpmn:startEvent id="sourceProcessStart" />
                  </bpmn:process>
                  <bpmndi:BPMNDiagram id="diagram">
                    <bpmndi:BPMNPlane id="plane" bpmnElement="sourceProcess" />
                  </bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """;

        String copied = service.copyForDefinition(source, "copiedProcess", "Copied process");

        assertThat(copied)
                .contains("id=\"copiedProcess\"")
                .contains("name=\"Copied process\"")
                .contains("bpmnElement=\"copiedProcess\"")
                .contains("id=\"sourceProcessStart\"")
                .doesNotContain("id=\"sourceProcess\"");
    }
}
