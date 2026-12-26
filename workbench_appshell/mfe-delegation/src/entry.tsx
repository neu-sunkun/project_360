import { Component, type ReactNode } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App } from './App'
import { createApi, type HostClient } from './api'
import './styles.css'
export const contractVersion = 1
type Props = { apiClient: HostClient; roles?: string[]; pathname: string; navigate(path: string): void; styleText?: string }
const instances = new WeakMap<HTMLElement, { root: Root; controller: AbortController; cache: QueryClient; shadow: ShadowRoot }>()
class Boundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() { return { failed: true } }
  render() { return this.state.failed ? <div role="alert">Delegation could not display this page. Open it again from Workbench.</div> : this.props.children }
}
export function mount(container: HTMLElement, props: Props) {
  if (!container || container.nodeType !== 1 || !props.apiClient?.request || !props.navigate
    || !/^\/my\/availability(?:\/|$)/.test(props.pathname?.split(/[?#]/)[0])) throw new Error('Delegation requires Workbench and its own route')
  unmount(container)
  const shadow = container.shadowRoot ?? container.attachShadow({ mode: 'open' })
  const style = document.createElement('style'); style.textContent = props.styleText ?? ''
  const surface = document.createElement('div'); shadow.replaceChildren(style, surface)
  const controller = new AbortController()
  const cache = new QueryClient({ defaultOptions: { queries: { retry: false, refetchOnWindowFocus: true, staleTime: 15000 }, mutations: { retry: false } } })
  const root = createRoot(surface)
  instances.set(container, { root, controller, cache, shadow })
  root.render(<Boundary><QueryClientProvider client={cache}><App api={createApi(props.apiClient, controller.signal)} pathname={props.pathname} navigate={props.navigate} /></QueryClientProvider></Boundary>)
}
export function unmount(container: HTMLElement) {
  const instance = instances.get(container)
  if (!instance) return
  instance.controller.abort(); instance.root.unmount(); instance.cache.clear(); instance.shadow.replaceChildren(); instances.delete(container)
}
