declare module 'bpmn-moddle' {
  export class BpmnModdle {
    constructor(packages?: Record<string, unknown>, options?: Record<string, unknown>)
    fromXML(xml: string): Promise<{ rootElement: any; warnings: Error[] }>
    toXML(element: any, options?: Record<string, unknown>): Promise<{ xml: string }>
  }
}
