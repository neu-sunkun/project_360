package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.BlankBpmnFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BlankBpmnFactoryTest {

    @Test
    void createsAVisualModelerReadyBlankProcess() {
        String xml = new BlankBpmnFactory().create("managerApproval", "Manager Approval");

        assertThat(xml).contains("<bpmn:process id=\"managerApproval\"")
                .contains("<bpmndi:BPMNPlane")
                .doesNotContain("<bpmn:startEvent");
    }
}

