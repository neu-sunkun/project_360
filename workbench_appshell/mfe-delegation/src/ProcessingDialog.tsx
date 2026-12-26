import { useLayoutEffect, useRef } from 'react'

/** Native top-layer modality also makes the surrounding Workbench shell inert. */
export function ProcessingDialog({ action }: Readonly<{ action: string }>) {
  const dialog = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const element = dialog.current!
    const root = element.getRootNode()
    const previous = root instanceof ShadowRoot ? root.activeElement : document.activeElement
    element.showModal()
    element.focus()
    const block = (event: Event) => { event.preventDefault(); event.stopImmediatePropagation() }
    const events = ['click', 'dblclick', 'auxclick', 'contextmenu', 'pointerdown', 'pointerup', 'mousedown', 'mouseup', 'keydown', 'keyup', 'submit'] as const
    for (const name of events) document.addEventListener(name, block, true)
    const leaving = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', leaving)
    return () => {
      for (const name of events) document.removeEventListener(name, block, true)
      window.removeEventListener('beforeunload', leaving)
      element.close()
      if (previous instanceof HTMLElement && previous.isConnected) previous.focus()
    }
  }, [])
  return <dialog ref={dialog} className="processing-dialog" aria-label={action} aria-busy="true" tabIndex={-1}
    onCancel={event => event.preventDefault()}>
    <p role="status">{action}</p><p>Please wait until the result is confirmed.</p>
  </dialog>
}
