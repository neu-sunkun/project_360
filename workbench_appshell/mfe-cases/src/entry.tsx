import { createRoot, type Root } from 'react-dom/client'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { Component, useEffect, type ReactNode } from 'react'
import { DirectoryUserNames } from '../../frontend/flowable-shared-components/src/components/DirectoryUserName'
import ModuleRoutes from './routes'
import { configureWorkflowPlatformRuntime } from '../../frontend/flowable-shared-components/src/platform/runtime'
import { createSurface, hostFetch, type HostProps } from '../../frontend/flowable-shared-components/src/hostIntegration'
import '../../frontend/flowable-shared-components/src/styles.css'
import '../../frontend/flowable-shared-components/src/responsive.css'
import './styles.css'
const instances = new WeakMap<HTMLElement, { root: Root; dispose(): void; controller: AbortController }>()
function Navigation({ initial, navigate }: { initial: string; navigate: HostProps['navigate'] }) {
  const location = useLocation()
  const path = location.pathname + location.search + location.hash
  useEffect(() => { if (path !== initial) navigate(path) }, [path, initial, navigate])
  return null
}
function NamedRoutes() {
  const location = useLocation()
  return <DirectoryUserNames key={location.pathname}><ModuleRoutes /></DirectoryUserNames>
}
export function mount(container: HTMLElement, props: HostProps) {
  unmount(container)
  validateProps(props)
  const controller = new AbortController()
  configureWorkflowPlatformRuntime({
    fetcher: hostFetch({request: config => props.apiClient.request({...config,signal:config.signal ? AbortSignal.any([config.signal as AbortSignal,controller.signal]) : controller.signal})}),
    workflowApiBasePath: '/services/workflow-platform/api/v1',
    caseApiBasePath: '/services/workflow-platform-cases/api/v1',
    notificationApiBasePath: '/services/workflow-platform-notifications/api/v1',
    roles: props.roles ?? [],
  })
  const view = createSurface(container, props.styleText)
  const root = createRoot(view.surface)
  instances.set(container, { root, dispose: view.dispose, controller })
  root.render(<MemoryRouter initialEntries={[props.pathname]}>
    <div className="workflow-platform-root workflow-platform-embedded">
      <Navigation initial={props.pathname} navigate={props.navigate} />
      <CasesBoundary><NamedRoutes /></CasesBoundary>
    </div>
  </MemoryRouter>)
}
export function unmount(container: HTMLElement) {
  const instance = instances.get(container)
  if (instance) { instance.controller.abort(); instance.root.unmount(); instance.dispose(); instances.delete(container) }
}

export const contractVersion = 1
function validateProps(props: HostProps) {
  const path = props.pathname?.split(/[?#]/)[0]
  if (!props.apiClient?.request || !props.navigate || !path || !(path === '/workflow/cases' || path.startsWith('/workflow/cases/'))) throw new Error('Cases requires the Workbench capabilities and Cases route')
}
class CasesBoundary extends Component<{children:ReactNode},{failed:boolean}> {
  state={failed:false}
  static getDerivedStateFromError(){return {failed:true}}
  render(){return this.state.failed ? <p className="alert error" role="alert">Cases could not display this page. Open Cases again from the sidebar.</p> : this.props.children}
}
