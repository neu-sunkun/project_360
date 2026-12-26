import { describe, expect, it } from 'vitest'
import { ensureBpmnDiagram } from './ensureBpmnDiagram'

const executableOnly = `<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" targetNamespace="test">
  <bpmn:process id="managerApproval" isExecutable="true">
    <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
    <bpmn:userTask id="approvalTask" name="Manager Approval"><bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing></bpmn:userTask>
    <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
    <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approvalTask" />
    <bpmn:sequenceFlow id="toEnd" sourceRef="approvalTask" targetRef="end" />
  </bpmn:process>
</bpmn:definitions>`

describe('BPMN diagram recovery', () => {
  it('creates visual shapes and edges for executable BPMN that has no BPMN-DI', () => {
    const result = ensureBpmnDiagram(executableOnly)
    const document = new DOMParser().parseFromString(result.xml, 'application/xml')

    expect(result.repaired).toBe(true)
    expect(document.getElementsByTagNameNS('http://www.omg.org/spec/BPMN/20100524/DI', 'BPMNDiagram')).toHaveLength(1)
    expect(document.getElementsByTagNameNS('http://www.omg.org/spec/BPMN/20100524/DI', 'BPMNShape')).toHaveLength(3)
    expect(document.getElementsByTagNameNS('http://www.omg.org/spec/BPMN/20100524/DI', 'BPMNEdge')).toHaveLength(2)
    expect(result.xml).toContain('bpmnElement="approvalTask"')
  })

  it('does not rewrite a BPMN document that already has a diagram and plane', () => {
    const withDiagram = executableOnly.replace(
      '</bpmn:definitions>',
      '<bpmndi:BPMNDiagram xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI" id="diagram"><bpmndi:BPMNPlane id="plane" bpmnElement="managerApproval" /></bpmndi:BPMNDiagram></bpmn:definitions>',
    )

    expect(ensureBpmnDiagram(withDiagram)).toEqual({ xml: withDiagram, repaired: false })
  })

  it('leaves malformed XML for the modeler to report', () => {
    expect(ensureBpmnDiagram('<bpmn:definitions>')).toEqual({
      xml: '<bpmn:definitions>',
      repaired: false,
    })
  })
})
