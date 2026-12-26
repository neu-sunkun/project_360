import { expect, it, vi } from 'vitest'
import type { RuntimeDiagram } from '../api/types'
import { loadApprovalPlan } from './workflowView'
it('counts explicit Approval Tasks and legacy tasks but excludes general work', async () => {
  const plan = await loadApprovalPlan({ workflowKey: 'test', workflowVersion: 1, bpmnXml: `<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn"><process id="p"><userTask id="legacy"/><userTask id="approval" app:userTaskAction="APPROVAL"/><userTask id="work" app:userTaskAction="COMPLETE"/><userTask id="review" app:userTaskAction="REVIEW"/></process></definitions>` }, async () => { throw Error('Unexpected child') })
  expect(plan.steps.map((step) => step.activityId)).toEqual(['legacy', 'approval'])
})

const definitions = (body: string) => `<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:app="https://uobkh.example/workflow-platform/bpmn"><process id="p">${body}</process></definitions>`
const flow = (from: string, to: string) => `<sequenceFlow id="${from}_${to}" sourceRef="${from}" targetRef="${to}"/>`
const branchXml = definitions(`<startEvent id="start"/><exclusiveGateway id="route"/><userTask id="short1"/><userTask id="short2"/><userTask id="long1"/><userTask id="long2"/><userTask id="long3"/><exclusiveGateway id="merge"/><userTask id="common"/><endEvent id="end"/>${flow('start', 'route')}${flow('route', 'short1')}${flow('route', 'long1')}${flow('short1', 'short2')}${flow('short2', 'merge')}${flow('long1', 'long2')}${flow('long2', 'long3')}${flow('long3', 'merge')}${flow('merge', 'common')}${flow('common', 'end')}`)
function diagram(bpmnXml: string, activeActivityIds: string[], completedActivityIds: string[] = []): RuntimeDiagram {
  return { processInstanceId: 'root', bpmnXml, activeActivityIds, completedActivityIds, childProcesses: [] }
}
async function planFor(runtime: RuntimeDiagram) {
  return loadApprovalPlan({ workflowKey: 'main', workflowVersion: 2, bpmnXml: runtime.bpmnXml },
    async () => { throw Error('Unexpected child') }, { diagram: runtime, loadDiagram: async () => { throw Error('Unexpected child diagram') } })
}

it.each([
  ['short1', [], ['short1', 'short2', 'common']],
  ['short2', ['short1'], ['short1', 'short2', 'common']],
  ['common', ['short1', 'short2', 'route', 'merge'], ['short1', 'short2', 'common']],
  ['long1', [], ['long1', 'long2', 'long3', 'common']],
  ['end', ['short1', 'short2', 'common'], ['short1', 'short2', 'common']],
])('counts only the selected branch and shared later approvals at %s', async (active, completed, expected) => {
  const plan = await planFor(diagram(branchXml, [active as string], completed as string[]))
  expect(plan.steps.map((step) => step.activityId)).toEqual(expected)
  expect(plan.routeResolved).toBe(true)
})

it('does not use a shared merge activity or the default branch as evidence of a chosen route', async () => {
  const plan = await planFor(diagram(branchXml.replace('id="route"', 'id="route" default="route_long1"'), ['common'], ['start', 'route', 'merge']))
  expect(plan.routeResolved).toBe(false)
})

it('uses an executed sequence flow when there is no branch-specific activity yet', async () => {
  const plan = await planFor(diagram(branchXml, [], ['route_short1']))
  expect(plan.steps.map((step) => step.activityId)).toEqual(['short1', 'short2', 'common'])
  expect(plan.routeResolved).toBe(true)
})

it('counts both parallel branches', async () => {
  const plan = await planFor(diagram(branchXml.replaceAll('exclusiveGateway', 'parallelGateway'), ['short1', 'long1']))
  expect(plan.steps).toHaveLength(6)
  expect(plan.routeResolved).toBe(true)
})

it('excludes unselected conditional activity flows even when the following gateways each have one output', async () => {
  const conditionFlow = (from: string, to: string) => `<sequenceFlow id="${from}_${to}" sourceRef="${from}" targetRef="${to}"><conditionExpression>route</conditionExpression></sequenceFlow>`
  const xml = definitions(`<startEvent id="start"/><businessRuleTask id="decision"/><exclusiveGateway id="shortRoute"/><exclusiveGateway id="longRoute"/>
    <userTask id="short1"/><userTask id="short2"/><userTask id="long1"/><userTask id="long2"/><userTask id="long3"/><endEvent id="end"/>
    ${flow('start', 'decision')}${conditionFlow('decision', 'shortRoute')}${conditionFlow('decision', 'longRoute')}${flow('shortRoute', 'short1')}${flow('longRoute', 'long1')}
    ${flow('short1', 'short2')}${flow('short2', 'end')}${flow('long1', 'long2')}${flow('long2', 'long3')}${flow('long3', 'end')}`)
  const plan = await planFor(diagram(xml, ['short1'], ['start', 'decision', 'decision_shortRoute', 'shortRoute']))
  expect(plan.steps.map((step) => step.activityId)).toEqual(['short1', 'short2'])
  expect(plan.routeResolved).toBe(true)
})

it('counts all conditional flows actually taken from an activity', async () => {
  const xml = branchXml.replace('<exclusiveGateway id="route"/>', '<serviceTask id="route"/>')
    .replaceAll('targetRef="short1"/>', 'targetRef="short1"><conditionExpression>route</conditionExpression></sequenceFlow>')
    .replaceAll('targetRef="long1"/>', 'targetRef="long1"><conditionExpression>route</conditionExpression></sequenceFlow>')
  const plan = await planFor(diagram(xml, ['short1', 'long1'], ['route', 'route_short1', 'route_long1']))
  expect(plan.steps).toHaveLength(6)
  expect(plan.routeResolved).toBe(true)
})

it('counts unconditional fan-out from an activity as concurrent work', async () => {
  const xml = branchXml.replace('<exclusiveGateway id="route"/>', '<serviceTask id="route"/>')
  const plan = await planFor(diagram(xml, ['short1', 'long1'], ['route']))
  expect(plan.steps).toHaveLength(6)
  expect(plan.routeResolved).toBe(true)
})

it('keeps later sequential approvals when an early-rejection route adds no approval steps', async () => {
  const xml = definitions(`<startEvent id="start"/><userTask id="first"/><exclusiveGateway id="result"/><userTask id="second"/><endEvent id="end"/>${flow('start', 'first')}${flow('first', 'result')}${flow('result', 'second')}${flow('result', 'end')}${flow('second', 'end')}`)
  const plan = await planFor(diagram(xml, ['first']))
  expect(plan.steps.map((step) => step.activityId)).toEqual(['first', 'second'])
  expect(plan.routeResolved).toBe(true)
})

it('excludes a bypassed optional approval after the gateway has reached its merge', async () => {
  const xml = definitions(`<startEvent id="start"/><userTask id="first"/><userTask id="second"/><exclusiveGateway id="optional"/><userTask id="third"/><exclusiveGateway id="merge"/><endEvent id="end"/>${flow('start', 'first')}${flow('first', 'second')}${flow('second', 'optional')}${flow('optional', 'third')}${flow('optional', 'merge')}${flow('third', 'merge')}${flow('merge', 'end')}`)
  const plan = await planFor(diagram(xml, ['end'], ['start', 'first', 'second', 'optional', 'merge']))
  expect(plan.steps.map((step) => step.activityId)).toEqual(['first', 'second'])
  expect(plan.routeResolved).toBe(true)
})

it('waits for a later decision between different approval routes', async () => {
  const plan = await planFor(diagram(branchXml, ['route'], ['start']))
  expect(plan.routeResolved).toBe(false)
})

it('does not report a unique-node count as the required decisions for an approval loop', async () => {
  const xml = definitions(`<startEvent id="start"/><userTask id="review"/><exclusiveGateway id="again"/><endEvent id="end"/>${flow('start', 'review')}${flow('review', 'again')}${flow('again', 'review')}${flow('again', 'end')}`)
  expect((await planFor(diagram(xml, ['review']))).routeResolved).toBe(false)
})

it('excludes skipped reusable calls and resolves nested routing using the executed child invocation', async () => {
  const call = (id: string, definitionId: string, version: number) => `<callActivity id="${id}" calledElement="child" app:reusableWorkflowId="${definitionId}" app:reusableWorkflowVersion="${version}"/>`
  const xml = definitions(`<startEvent id="start"/><exclusiveGateway id="route"/>${call('taken', 'child-definition', 7)}${call('skipped', 'other-definition', 9)}<endEvent id="end"/>${flow('start', 'route')}${flow('route', 'taken')}${flow('route', 'skipped')}${flow('taken', 'end')}${flow('skipped', 'end')}`)
  const runtime = diagram(xml, ['taken'])
  runtime.childProcesses = [{ callActivityId: 'taken', processInstanceId: 'child-1', workflowKey: 'child', workflowVersion: 7, status: 'RUNNING' }]
  const loadVersion = vi.fn(async () => ({ bpmnXml: branchXml }))
  const loadDiagram = vi.fn(async () => diagram(branchXml, ['short2'], ['short1']))
  const plan = await loadApprovalPlan({ workflowKey: 'main', workflowVersion: 2, bpmnXml: xml }, loadVersion, { diagram: runtime, loadDiagram })
  expect(plan.steps.map((step) => step.activityId)).toEqual(['short1', 'short2', 'common'])
  expect(plan.steps.every((step) => step.workflowVersion === 7)).toBe(true)
  expect(plan.routeResolved).toBe(true)
  expect(loadVersion).toHaveBeenCalledExactlyOnceWith('child-definition', 7)
  expect(loadDiagram).toHaveBeenCalledExactlyOnceWith('child-1')
})

it('keeps separate route evidence for two calls to the same reusable version', async () => {
  const call = (id: string) => `<callActivity id="${id}" calledElement="child" app:reusableWorkflowId="child-definition" app:reusableWorkflowVersion="7"/>`
  const xml = definitions(`<startEvent id="start"/>${call('first')}${call('second')}<endEvent id="end"/>${flow('start', 'first')}${flow('first', 'second')}${flow('second', 'end')}`)
  const runtime = diagram(xml, ['second'], ['first'])
  runtime.childProcesses = ['first', 'second'].map((id) => ({ callActivityId: id, processInstanceId: id, workflowKey: 'child', workflowVersion: 7, status: 'RUNNING' }))
  const plan = await loadApprovalPlan({ workflowKey: 'main', workflowVersion: 2, bpmnXml: xml },
    async () => ({ bpmnXml: branchXml }), { diagram: runtime, loadDiagram: async (id) => diagram(branchXml, [id === 'first' ? 'short1' : 'long1']) })
  expect(plan.steps.map((step) => step.activityId)).toEqual(['short1', 'short2', 'common', 'long1', 'long2', 'long3', 'common'])
  expect(plan.routeResolved).toBe(true)
})
