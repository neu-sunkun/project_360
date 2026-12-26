import type { ExecutionTimelineEvent, RuntimeDiagram } from '../api/types'

const BPMN_NS = 'http://www.omg.org/spec/BPMN/20100524/MODEL'
const APP_NS = 'https://uobkh.example/workflow-platform/bpmn'
const FLOWABLE_NS = 'http://flowable.org/bpmn'

export interface ApprovalPlanStep {
  workflowKey: string
  workflowVersion: number
  activityId: string
  name: string
  configuredAssignee?: string
  configuredCandidateGroup?: string
  approvalsRequired?: number
}

export interface ApprovalPlan {
  steps: ApprovalPlanStep[]
  routeDependent: boolean
  routeResolved?: boolean
}

interface ApprovalExecution {
  diagram: RuntimeDiagram
  loadDiagram: (processInstanceId: string) => Promise<RuntimeDiagram>
}

interface WorkflowSource {
  workflowKey: string
  workflowVersion: number
  bpmnXml: string
}

export async function loadApprovalPlan(
  root: WorkflowSource,
  loadVersion: (definitionId: string, version: number) => Promise<Pick<WorkflowSource, 'bpmnXml'>>,
  execution?: ApprovalExecution,
): Promise<ApprovalPlan> {
  return readWorkflow(root, loadVersion, new Set(), execution)
}

async function readWorkflow(
  source: WorkflowSource,
  loadVersion: (definitionId: string, version: number) => Promise<Pick<WorkflowSource, 'bpmnXml'>>,
  ancestors: Set<string>,
  execution?: ApprovalExecution,
): Promise<ApprovalPlan> {
  const document = new DOMParser().parseFromString(source.bpmnXml, 'application/xml')
  if (document.getElementsByTagName('parsererror').length > 0) {
    throw new Error(`Could not read approval steps from ${source.workflowKey} v${source.workflowVersion}`)
  }

  const route = readRoute(document, execution?.diagram)
  const steps: ApprovalPlanStep[] = Array.from(document.getElementsByTagNameNS(BPMN_NS, 'userTask'))
    .filter((task) => route.nodes.has(task.getAttribute('id') || '')
      && (!attribute(task, APP_NS, 'userTaskAction') || attribute(task, APP_NS, 'userTaskAction') === 'APPROVAL'))
    .map((task) => ({
    workflowKey: source.workflowKey,
    workflowVersion: source.workflowVersion,
    activityId: task.getAttribute('id') || 'approval',
    name: task.getAttribute('name') || 'Approval',
    approvalsRequired: attribute(task, APP_NS, 'approvalMode') === 'GROUP_VOTING'
      ? Number(attribute(task, APP_NS, 'approvalsRequired')) : undefined,
    configuredAssignee: attribute(task, APP_NS, 'assignee') || attribute(task, FLOWABLE_NS, 'assignee'),
    configuredCandidateGroup: attribute(task, APP_NS, 'candidateGroup')
      || attribute(task, FLOWABLE_NS, 'candidateGroups'),
  }))

  let routeDependent = route.routeDependent
  let routeResolved = true
  const approvalNodes = new Set(steps.map((step) => step.activityId))
  const childPlans = await Promise.all(Array.from(document.getElementsByTagNameNS(BPMN_NS, 'callActivity'))
    .filter((callActivity) => route.nodes.has(callActivity.getAttribute('id') || ''))
    .map(async (callActivity) => {
      const definitionId = attribute(callActivity, APP_NS, 'reusableWorkflowId')
      const version = Number(attribute(callActivity, APP_NS, 'reusableWorkflowVersion'))
      const childKey = callActivity.getAttribute('calledElement') || callActivity.getAttribute('name') || 'Reusable workflow'
      if (!definitionId || !Number.isInteger(version) || version < 1) return undefined

      const reference = `${definitionId}:${version}`
      if (ancestors.has(reference)) return undefined
      const child = await loadVersion(definitionId, version)
      const nextAncestors = new Set(ancestors)
      nextAncestors.add(reference)
      const executedChildren = execution?.diagram.childProcesses.filter((child) => child.callActivityId === callActivity.getAttribute('id')) ?? []
      const childDiagram = executedChildren[0] && execution
        ? await execution.loadDiagram(executedChildren[0].processInstanceId) : undefined
      const plan = await readWorkflow({
        workflowKey: executedChildren[0]?.workflowKey || childKey,
        workflowVersion: version,
        bpmnXml: childDiagram?.bpmnXml || child.bpmnXml,
      }, loadVersion, nextAncestors, childDiagram && execution
        ? { diagram: childDiagram, loadDiagram: execution.loadDiagram } : undefined)
      if (executedChildren.length > 1) plan.routeResolved = false
      if (plan.steps.length > 0) approvalNodes.add(callActivity.getAttribute('id') || '')
      return plan
    }))

  for (const child of childPlans) {
    if (!child) continue
    steps.push(...child.steps)
    routeDependent ||= child.routeDependent
    routeResolved &&= child.routeResolved !== false
  }
  return { steps, routeDependent, routeResolved: routeResolved && route.resolved(approvalNodes) }
}

// Execution evidence is scoped to this invocation. Shared nodes after a merge
// cannot identify a branch; only a traversed flow or branch-specific activity can.
function readRoute(document: Document, diagram?: RuntimeDiagram) {
  const elements = Array.from(document.getElementsByTagNameNS(BPMN_NS, '*'))
  const allNodes = new Set(elements.filter((element) => element.localName !== 'sequenceFlow')
    .map((element) => element.getAttribute('id') || '').filter(Boolean))
  const outgoing = new Map<string, Array<{ id: string; target: string; conditional: boolean }>>()
  for (const flow of elements.filter((element) => element.localName === 'sequenceFlow')) {
    const source = flow.getAttribute('sourceRef') || ''
    const edges = outgoing.get(source) || []
    edges.push({ id: flow.getAttribute('id') || '', target: flow.getAttribute('targetRef') || '',
      conditional: flow.getElementsByTagNameNS(BPMN_NS, 'conditionExpression').length > 0 })
    outgoing.set(source, edges)
  }
  const observed = new Set([...(diagram?.completedActivityIds || []), ...(diagram?.activeActivityIds || []),
    ...(diagram?.childProcesses.map((child) => child.callActivityId) || [])])
  const reachable = (start: string, stop?: string) => {
    const seen = new Set<string>()
    const pending = [start]
    while (pending.length) {
      const id = pending.pop()!
      if (id === stop || seen.has(id)) continue
      seen.add(id)
      pending.push(...(outgoing.get(id) || []).map((edge) => edge.target))
    }
    return seen
  }
  const unresolved: string[] = []
  const routingSources = elements.filter((element) => element.localName !== 'parallelGateway'
    && (element.localName === 'exclusiveGateway'
      || outgoing.get(element.getAttribute('id') || '')?.some((edge) => edge.conditional)))
  for (const source of routingSources) {
    const id = source.getAttribute('id') || ''
    const edges = outgoing.get(id) || []
    if (edges.length < 2) continue
    const executedFlows = edges.filter((edge) => observed.has(edge.id))
    // Activities can route through conditional flows without a splitting
    // gateway. Preserve every recorded outgoing flow if several were taken.
    if (executedFlows.length > 0 && diagram?.completedActivityIds.includes(id)) {
      outgoing.set(id, executedFlows)
      continue
    }
    const branches = edges.map((edge) => reachable(edge.target, id))
    let selected = edges.filter((edge, index) => observed.has(edge.id)
      || [...branches[index]].some((node) => observed.has(node)
        && branches.every((branch, other) => other === index || !branch.has(node))))
    // A bypass can go straight to a merge without its own activity. A complete
    // observed path from this completed gateway to the merge identifies it.
    if (selected.length === 0 && diagram?.completedActivityIds.includes(id)
      && !edges.some((edge) => reachable(edge.target).has(id))) {
      const anchors = new Set([...branches[0]].filter((node) => observed.has(node)
        && branches.every((branch) => branch.has(node))))
      selected = edges.filter((edge) => {
        const pending = [edge.target]
        const seen = new Set<string>()
        while (pending.length) {
          const node = pending.pop()!
          if (seen.has(node) || !observed.has(node)) continue
          if (anchors.has(node)) return true
          seen.add(node)
          pending.push(...(outgoing.get(node) || []).map((next) => next.target))
        }
        return false
      })
    }
    if (selected.length === 1 || (selected.length > 1 && source.localName !== 'exclusiveGateway'
      && diagram?.completedActivityIds.includes(id))) outgoing.set(id, selected)
    else unresolved.push(id)
  }
  const starts = elements.filter((element) => element.localName === 'startEvent').map((element) => element.getAttribute('id') || '')
  const nodes = starts.length ? new Set(starts.flatMap((id) => [...reachable(id)])) : allNodes
  return {
    nodes,
    routeDependent: routingSources.length > 0,
    resolved: (approvals: Set<string>) => {
      for (const id of unresolved.filter((id) => nodes.has(id))) {
        const branches = (outgoing.get(id) || []).map((edge) => new Set([...reachable(edge.target, id)].filter((node) => approvals.has(node))))
        // Early rejection/termination does not add another approval path. If
        // alternatives contain different approval steps, wait for route evidence.
        if (!branches.some((largest) => branches.every((branch) => [...branch].every((node) => largest.has(node))))) return false
      }
      // A repeated approval cannot be counted accurately from unique BPMN nodes.
      return ![...approvals].some((id) => (outgoing.get(id) || []).some((edge) => reachable(edge.target).has(id)))
    },
  }
}

function attribute(element: Element, namespace: string, localName: string) {
  return element.getAttributeNS(namespace, localName) || undefined
}

export function approvalStepName(plan: ApprovalPlan | undefined, event: ExecutionTimelineEvent) {
  return plan?.steps.find((step) => step.workflowKey === event.workflowKey
    && step.workflowVersion === event.workflowVersion && step.activityId === event.activityId)?.name
    || 'User task'
}

export function detailText(event: ExecutionTimelineEvent, key: string) {
  const value = event.details?.[key]
  return typeof value === 'string' && value.trim() ? value : undefined
}
