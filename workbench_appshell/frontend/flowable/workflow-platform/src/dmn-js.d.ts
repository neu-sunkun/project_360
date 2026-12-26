declare module 'dmn-js/lib/Modeler' {
  export default class Modeler {
    on(event: 'viewer.created', callback: (event: { viewer: { on(event: string, callback: () => void): void } }) => void): void
    constructor(options: Record<string, unknown>)
    importXML(xml: string): Promise<unknown>
    saveXML(options?: Record<string, unknown>): Promise<{ xml: string }>
    destroy(): void
  }
}

declare module 'dmn-js/lib/Viewer' {
  export default class Viewer {
    constructor(options: Record<string, unknown>)
    importXML(xml: string): Promise<unknown>
    destroy(): void
  }
}
