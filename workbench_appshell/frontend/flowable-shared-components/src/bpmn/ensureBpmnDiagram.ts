const BPMN_NS = 'http://www.omg.org/spec/BPMN/20100524/MODEL'
const BPMNDI_NS = 'http://www.omg.org/spec/BPMN/20100524/DI'
const DC_NS = 'http://www.omg.org/spec/DD/20100524/DC'
const DI_NS = 'http://www.omg.org/spec/DD/20100524/DI'
const XMLNS_NS = 'http://www.w3.org/2000/xmlns/'

const eventTypes = new Set([
  'startEvent',
  'endEvent',
  'intermediateCatchEvent',
  'intermediateThrowEvent',
  'boundaryEvent',
])

const gatewayTypes = new Set([
  'exclusiveGateway',
  'parallelGateway',
  'inclusiveGateway',
  'eventBasedGateway',
  'complexGateway',
])

const ignoredProcessChildren = new Set([
  'sequenceFlow',
  'documentation',
  'extensionElements',
  'laneSet',
  'dataObject',
  'dataObjectReference',
  'dataStoreReference',
  'property',
  'correlationSubscription',
])

interface Bounds {
  x: number
  y: number
  width: number
  height: number
}

interface Flow {
  id: string
  sourceRef: string
  targetRef: string
}

export interface DiagramRepairResult {
  xml: string
  repaired: boolean
}

/**
 * Adds a deterministic, editable BPMN-DI layout when executable BPMN was
 * created through the API without visual coordinates. Existing diagrams are
 * left untouched.
 */
export function ensureBpmnDiagram(xml: string): DiagramRepairResult {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  if (document.getElementsByTagName('parsererror').length > 0) {
    return { xml, repaired: false }
  }

  const definitions = document.documentElement
  const process = Array.from(definitions.children).find(
    (element) => element.namespaceURI === BPMN_NS && element.localName === 'process',
  )
  if (!process) return { xml, repaired: false }

  const existingDiagram = document.getElementsByTagNameNS(BPMNDI_NS, 'BPMNDiagram')[0]
  const existingPlane = document.getElementsByTagNameNS(BPMNDI_NS, 'BPMNPlane')[0]
  if (existingDiagram && existingPlane) return { xml, repaired: false }

  definitions.setAttributeNS(XMLNS_NS, 'xmlns:bpmndi', BPMNDI_NS)
  definitions.setAttributeNS(XMLNS_NS, 'xmlns:dc', DC_NS)
  definitions.setAttributeNS(XMLNS_NS, 'xmlns:di', DI_NS)

  const processId = process.getAttribute('id') || 'Process'
  const diagram = existingDiagram ?? document.createElementNS(BPMNDI_NS, 'bpmndi:BPMNDiagram')
  if (!existingDiagram) {
    diagram.setAttribute('id', `BPMNDiagram_${safeId(processId)}`)
    definitions.appendChild(diagram)
  }

  const plane = document.createElementNS(BPMNDI_NS, 'bpmndi:BPMNPlane')
  plane.setAttribute('id', `BPMNPlane_${safeId(processId)}`)
  plane.setAttribute('bpmnElement', processId)
  diagram.appendChild(plane)

  const nodes = Array.from(process.children).filter(isFlowNode)
  const nodeIds = new Set(nodes.map((node) => node.getAttribute('id')).filter(isPresent))
  const flows = Array.from(process.children)
    .filter((element) => element.namespaceURI === BPMN_NS && element.localName === 'sequenceFlow')
    .map((element): Flow | null => {
      const id = element.getAttribute('id')
      const sourceRef = element.getAttribute('sourceRef')
      const targetRef = element.getAttribute('targetRef')
      return id && sourceRef && targetRef && nodeIds.has(sourceRef) && nodeIds.has(targetRef)
        ? { id, sourceRef, targetRef }
        : null
    })
    .filter(isPresent)

  const boundsById = layout(nodes, flows)
  for (const node of nodes) {
    const id = node.getAttribute('id')
    if (!id) continue
    const bounds = boundsById.get(id)
    if (!bounds) continue
    const shape = document.createElementNS(BPMNDI_NS, 'bpmndi:BPMNShape')
    shape.setAttribute('id', `BPMNShape_${safeId(id)}`)
    shape.setAttribute('bpmnElement', id)
    const boundsElement = document.createElementNS(DC_NS, 'dc:Bounds')
    setNumberAttributes(boundsElement, bounds)
    shape.appendChild(boundsElement)
    plane.appendChild(shape)
  }

  for (const flow of flows) {
    const source = boundsById.get(flow.sourceRef)
    const target = boundsById.get(flow.targetRef)
    if (!source || !target) continue
    const edge = document.createElementNS(BPMNDI_NS, 'bpmndi:BPMNEdge')
    edge.setAttribute('id', `BPMNEdge_${safeId(flow.id)}`)
    edge.setAttribute('bpmnElement', flow.id)
    edge.appendChild(waypoint(document, source.x + source.width, source.y + source.height / 2))
    edge.appendChild(waypoint(document, target.x, target.y + target.height / 2))
    plane.appendChild(edge)
  }

  return { xml: new XMLSerializer().serializeToString(document), repaired: true }
}

function isFlowNode(element: Element): boolean {
  return element.namespaceURI === BPMN_NS
    && Boolean(element.getAttribute('id'))
    && !ignoredProcessChildren.has(element.localName)
}

function layout(nodes: Element[], flows: Flow[]): Map<string, Bounds> {
  const ids = nodes.map((node) => node.getAttribute('id')).filter(isPresent)
  const depth = new Map(ids.map((id) => [id, 0]))
  const incomingCount = new Map(ids.map((id) => [id, 0]))
  const outgoing = new Map(ids.map((id) => [id, [] as string[]]))

  for (const flow of flows) {
    incomingCount.set(flow.targetRef, (incomingCount.get(flow.targetRef) ?? 0) + 1)
    outgoing.get(flow.sourceRef)?.push(flow.targetRef)
  }

  const queue = ids.filter((id) => incomingCount.get(id) === 0)
  const visited = new Set<string>()
  while (queue.length > 0) {
    const source = queue.shift()!
    visited.add(source)
    for (const target of outgoing.get(source) ?? []) {
      depth.set(target, Math.max(depth.get(target) ?? 0, (depth.get(source) ?? 0) + 1))
      const remaining = (incomingCount.get(target) ?? 1) - 1
      incomingCount.set(target, remaining)
      if (remaining === 0) queue.push(target)
    }
  }

  let fallbackDepth = Math.max(0, ...depth.values())
  for (const id of ids) {
    if (!visited.has(id)) depth.set(id, ++fallbackDepth)
  }

  const rowByDepth = new Map<number, number>()
  const result = new Map<string, Bounds>()
  for (const node of nodes) {
    const id = node.getAttribute('id')
    if (!id) continue
    const column = depth.get(id) ?? 0
    const row = rowByDepth.get(column) ?? 0
    rowByDepth.set(column, row + 1)
    const { width, height } = dimensions(node.localName)
    result.set(id, {
      x: 120 + column * 180,
      y: 120 + row * 140,
      width,
      height,
    })
  }
  return result
}

function dimensions(type: string): Pick<Bounds, 'width' | 'height'> {
  if (eventTypes.has(type)) return { width: 36, height: 36 }
  if (gatewayTypes.has(type)) return { width: 50, height: 50 }
  return { width: 100, height: 80 }
}

function waypoint(document: XMLDocument, x: number, y: number): Element {
  const point = document.createElementNS(DI_NS, 'di:waypoint')
  point.setAttribute('x', String(x))
  point.setAttribute('y', String(y))
  return point
}

function setNumberAttributes(element: Element, bounds: Bounds): void {
  element.setAttribute('x', String(bounds.x))
  element.setAttribute('y', String(bounds.y))
  element.setAttribute('width', String(bounds.width))
  element.setAttribute('height', String(bounds.height))
}

function safeId(value: string): string {
  return value.replace(/[^A-Za-z0-9_.-]/g, '_')
}

function isPresent<T>(value: T | null | undefined): value is T {
  return value !== null && value !== undefined
}
