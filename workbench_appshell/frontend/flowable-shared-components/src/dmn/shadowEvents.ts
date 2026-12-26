// dmn-js/Inferno delegates editing and popup dismissal to document listeners.
// Preserve the inner target for this canvas before Shadow DOM retargets it.
export function bindDmnShadowEvents(canvas: HTMLElement): () => void {
  if (!(canvas.getRootNode() instanceof ShadowRoot)) return () => {}
  const types = ['click', 'dblclick', 'contextmenu', 'mousedown', 'focusin']
  const preserveTarget = (event: Event) => {
    const target = event.composedPath()[0]
    if (target instanceof Node && canvas.contains(target)) {
      Object.defineProperty(event, 'target', { configurable: true, value: target })
    }
  }
  types.forEach((type) => canvas.addEventListener(type, preserveTarget, true))
  return () => types.forEach((type) => canvas.removeEventListener(type, preserveTarget, true))
}
