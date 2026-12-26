export interface BpmnElement {
  id: string
  type: string
  businessObject: {
    $type: string
    id: string
    name?: string
    calledElement?: string
    get(name: string): unknown
  }
  incoming?: unknown[]
  outgoing?: unknown[]
}

export interface BpmnModelerLike {
  importXML(xml: string): Promise<{ warnings: unknown[] }>
  saveXML(options: { format: boolean }): Promise<{ xml: string }>
  get<T = unknown>(service: string): T
  destroy(): void
}

export interface Modeling {
  updateProperties(element: BpmnElement, properties: Record<string, unknown>): void
}

export interface BpmnFactory {
  create(type: string, properties?: Record<string, unknown>): unknown
}

export interface EventBus {
  on(event: string, callback: (event: Record<string, unknown>) => void): void
  off(event: string, callback: (event: Record<string, unknown>) => void): void
}
