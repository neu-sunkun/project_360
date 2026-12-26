package com.uobkh.workflowplatform.workflowdefinition.application;

import org.springframework.stereotype.Component;

@Component
public class BlankBpmnFactory {

    public String create(String workflowKey, String workflowName) {
        String safeName = escape(workflowName);
        String safeKey = escape(workflowKey);
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                  xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                  xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
                  xmlns:flowable="http://flowable.org/bpmn"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  id="Definitions_%s"
                  targetNamespace="https://uobkh.example/workflow-platform">
                  <bpmn:process id="%s" name="%s" isExecutable="true" />
                  <bpmndi:BPMNDiagram id="BPMNDiagram_%s">
                    <bpmndi:BPMNPlane id="BPMNPlane_%s" bpmnElement="%s" />
                  </bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """.formatted(safeKey, safeKey, safeName, safeKey, safeKey, safeKey);
    }

    private String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}

