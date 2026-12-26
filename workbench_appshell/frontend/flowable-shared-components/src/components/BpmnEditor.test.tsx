import { act, render, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { BpmnEditor } from './BpmnEditor'

const modeler = vi.hoisted(() => {
  const canvas = { zoom: vi.fn() }
  const eventBus = { on: vi.fn(), off: vi.fn() }
  return {
    importXML: vi.fn().mockResolvedValue({ warnings: [] }),
    saveXML: vi.fn().mockResolvedValue({ xml: '<definitions />' }),
    destroy: vi.fn(),
    get: vi.fn((service: string) => service === 'canvas' ? canvas : service === 'eventBus' ? eventBus : {}),
    canvas,
    eventBus,
  }
})

vi.mock('bpmn-js/lib/Modeler', () => ({
  default: class {
    importXML = modeler.importXML
    saveXML = modeler.saveXML
    destroy = modeler.destroy
    get = modeler.get
  },
}))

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

beforeEach(() => vi.clearAllMocks())

describe('BPMN editor adapter', () => {
  it('reports imported content, edits and undo, then stops tracking after unmount', async () => {
    const report = vi.fn()
    const view = render(<BpmnEditor xml={executableOnly} reusableVersions={[]} decisionVersions={[]} onError={vi.fn()} onContentChange={report} />)
    await waitFor(() => expect(report).toHaveBeenLastCalledWith('<definitions />'))
    const changed = modeler.eventBus.on.mock.calls.find(([event]) => event === 'commandStack.changed')![1]
    modeler.saveXML.mockResolvedValueOnce({ xml: '<definitions name="edited" />' })
    act(() => changed())
    expect(report).toHaveBeenLastCalledWith(null)
    await waitFor(() => expect(report).toHaveBeenLastCalledWith('<definitions name="edited" />'))
    act(() => changed())
    await waitFor(() => expect(report).toHaveBeenLastCalledWith('<definitions />'))
    view.unmount()
    expect(modeler.eventBus.off).toHaveBeenCalledWith('commandStack.changed', changed)
    report.mockClear();act(() => changed())
    expect(report).not.toHaveBeenCalled()
  })

  it('repairs missing diagram data before importing API-authored BPMN', async () => {
    const onError = vi.fn()
    const view = render(
      <BpmnEditor
        xml={executableOnly}
        reusableVersions={[]}
        decisionVersions={[]}
        onError={onError}
      />,
    )

    await waitFor(() => expect(modeler.importXML).toHaveBeenCalledOnce())
    const importedXml = modeler.importXML.mock.calls[0][0]
    expect(importedXml).toContain('bpmndi:BPMNDiagram')
    expect(importedXml).toContain('bpmnElement="approvalTask"')
    expect(importedXml).toContain('bpmnElement="toTask"')
    expect(modeler.canvas.zoom).toHaveBeenCalledWith('fit-viewport')
    expect(onError).not.toHaveBeenCalled()

    view.unmount()
    expect(modeler.destroy).toHaveBeenCalled()
  })
})
