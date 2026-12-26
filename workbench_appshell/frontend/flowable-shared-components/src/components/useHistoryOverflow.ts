import { useLayoutEffect, useState, type RefObject } from 'react'

/** Show the jump only when the history itself cannot fit in its mounted scrollport. */
export function useHistoryOverflow(history: RefObject<HTMLElement | null>, expanded: boolean) {
  const [overflow, setOverflow] = useState(false)

  useLayoutEffect(() => {
    const element = history.current
    if (!expanded || !element) return
    let ancestor = parentElement(element)
    while (ancestor && !/(auto|scroll)/.test(getComputedStyle(ancestor).overflowY)) {
      ancestor = parentElement(ancestor)
    }
    const scrollArea = ancestor ?? document.scrollingElement ?? document.documentElement
    const content = element.closest<HTMLElement>('.runtime-section') ?? element
    const measure = () => {
      // A final, standalone jump link must not create the overflow that keeps itself visible.
      const controls = element.querySelector<HTMLElement>('.execution-timeline-controls, .definition-audit-controls')
      const jumpOnly = controls && !controls.querySelector('button')
      const footerHeight = jumpOnly ? controls.offsetHeight + (parseFloat(getComputedStyle(controls).marginTop) || 0) : 0
      const historyStyle = getComputedStyle(element)
      const scrollStyle = getComputedStyle(scrollArea)
      // Reserve the anchor's top clearance (including sticky tabs), not earlier page sections.
      const topClearance = Math.max(parseFloat(historyStyle.scrollMarginTop) || 0, parseFloat(scrollStyle.scrollPaddingTop) || 0)
      const bottomClearance = parseFloat(scrollStyle.scrollPaddingBottom) || 0
      const availableHeight = scrollArea.clientHeight - topClearance - bottomClearance
      setOverflow(content.scrollHeight - footerHeight > availableHeight + 1)
    }
    measure()
    const resize = typeof ResizeObserver === 'undefined' ? undefined : new ResizeObserver(measure)
    resize?.observe(element)
    resize?.observe(scrollArea)
    resize?.observe(content)
    const mutations = new MutationObserver(measure)
    mutations.observe(scrollArea, { childList: true, subtree: true, attributes: true })
    // Observing the host does not observe mutations inside its shadow root.
    mutations.observe(element, { childList: true, subtree: true, attributes: true })
    window.addEventListener('resize', measure)
    return () => {
      resize?.disconnect()
      mutations.disconnect()
      window.removeEventListener('resize', measure)
    }
  })

  return expanded && overflow
}

function parentElement(element: Element): HTMLElement | null {
  if (element.parentElement) return element.parentElement
  const root = element.getRootNode()
  return root instanceof ShadowRoot && root.host instanceof HTMLElement ? root.host : null
}
