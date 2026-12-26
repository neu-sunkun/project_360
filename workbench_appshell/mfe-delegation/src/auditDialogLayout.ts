/** Fit the top-layer dialog to the visible host workspace, outside shell navigation. */
export function fitAuditDialogToWorkspace(dialog: HTMLDialogElement) {
  const view = dialog.ownerDocument.defaultView!
  const root = dialog.getRootNode()
  const workspace = root instanceof ShadowRoot ? root.host.closest('main') : null
  const update = () => {
    const viewport = view.visualViewport
    const viewportLeft = viewport?.offsetLeft ?? 0
    const viewportTop = viewport?.offsetTop ?? 0
    const viewportRight = viewportLeft + (viewport?.width ?? view.innerWidth)
    const viewportBottom = viewportTop + (viewport?.height ?? view.innerHeight)
    const bounds = workspace?.getBoundingClientRect()
    const left = Math.max(viewportLeft, bounds?.left ?? viewportLeft)
    const top = Math.max(viewportTop, bounds?.top ?? viewportTop)
    const width = Math.max(0, Math.min(viewportRight, bounds?.right ?? viewportRight) - left)
    const height = Math.max(0, Math.min(viewportBottom, bounds?.bottom ?? viewportBottom) - top)
    Object.assign(dialog.style, {
      left: `${left + width * 0.1}px`, top: `${top + height * 0.1}px`,
      width: `${width * 0.8}px`, height: `${height * 0.8}px`,
    })
  }
  update()
  // Observe the external shell main, never the dialog or its size-dependent content.
  const observer = workspace ? new ResizeObserver(update) : null
  if (workspace) observer?.observe(workspace)
  view.addEventListener('resize', update)
  view.visualViewport?.addEventListener('resize', update)
  view.visualViewport?.addEventListener('scroll', update)
  return () => {
    observer?.disconnect()
    view.removeEventListener('resize', update)
    view.visualViewport?.removeEventListener('resize', update)
    view.visualViewport?.removeEventListener('scroll', update)
  }
}
