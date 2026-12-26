import { useRef } from 'react'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { useHistoryOverflow } from './useHistoryOverflow'

function History({ expanded = true, more = true }: { expanded?: boolean; more?: boolean }) {
  const history = useRef<HTMLDivElement>(null)
  const showTop = useHistoryOverflow(history, expanded)
  return <div ref={history} data-testid="history">
    <article>Milestone</article>
    <div className="execution-timeline-controls">
      {more && <button type="button">Show more</button>}
      {showTop && <a href="#top">Move to top</a>}
    </div>
  </div>
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals() })

it('hides the jump when the history fits even though earlier sections make the page overflow', () => {
  let height = 500
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.dataset.testid === 'history' ? height : 3000
  })
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
  const { rerender } = render(<History />)
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
  height = 900
  fireEvent(window, new Event('resize'))
  expect(screen.getByRole('link', { name: 'Move to top' })).toBeInTheDocument()
  rerender(<History expanded={false} />)
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
  rerender(<History />)
  height = 500
  fireEvent(window, new Event('resize'))
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})

it('measures the nearest scrollport across a module shadow root and observes content resizing', () => {
  let notify!: ResizeObserverCallback
  const disconnect = vi.fn()
  vi.stubGlobal('ResizeObserver', class {
    constructor(callback: ResizeObserverCallback) { notify = callback }
    observe = vi.fn()
    disconnect = disconnect
  })
  const scrollport = document.createElement('div')
  scrollport.style.overflowY = 'auto'
  let height = 400
  Object.defineProperties(scrollport, { scrollHeight: { value: 3000 }, clientHeight: { value: 500 } })
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.dataset.testid === 'history' ? height : 0
  })
  const host = document.createElement('div')
  scrollport.append(host)
  document.body.append(scrollport)
  const mount = document.createElement('div')
  host.attachShadow({ mode: 'open' }).append(mount)
  const { container, unmount } = render(<History />, { container: mount })
  expect(container.querySelector('a')).toBeNull()
  height = 800
  act(() => notify([], {} as ResizeObserver))
  expect(container.querySelector('a')).toHaveTextContent('Move to top')
  height = 500
  act(() => notify([], {} as ResizeObserver))
  expect(container.querySelector('a')).toBeNull()
  unmount()
  expect(disconnect).toHaveBeenCalled()
  scrollport.remove()
})

it('does not keep a final jump link visible when only its own height causes overflow', () => {
  let baseHeight = 800
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(() =>
    baseHeight + (document.querySelector('a') ? 44 : 0))
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.classList.contains('execution-timeline-controls') && this.querySelector('a') ? 44 : 0
  })
  render(<History more={false} />)
  expect(screen.getByRole('link')).toBeInTheDocument()
  baseHeight = 500
  fireEvent(window, new Event('resize'))
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})

it('includes the timeline heading and reserves clearance for sticky controls', () => {
  let sectionHeight = 450
  vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(500)
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.classList.contains('runtime-section') ? sectionHeight : 300
  })
  render(<section className="runtime-section"><h2>Current process timeline</h2><History /></section>)
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
  screen.getByTestId('history').style.scrollMarginTop = '76px'
  fireEvent(window, new Event('resize'))
  expect(screen.getByRole('link')).toBeInTheDocument()
  sectionHeight = 400
  fireEvent(window, new Event('resize'))
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})
