import {lazy, Suspense, useLayoutEffect, useRef} from 'react'
import {Navigate, Route, Routes, useLocation} from 'react-router-dom'
import {DirectoryUserNames} from '../../../flowable-shared-components/src/components/DirectoryUserName'
import {configureWorkflowPlatformRuntime} from '../../../flowable-shared-components/src/platform/runtime'
import {hostFetch, type HostProps} from '../../../flowable-shared-components/src/hostIntegration'
import {WorkflowNavigation} from './components/WorkflowBackLink'
import '../../../flowable-shared-components/src/styles.css'
import '../../../flowable-shared-components/src/responsive.css'
import './pages/incidents.css'
const WorkflowsPage = lazy(() => import('./pages/WorkflowsPage').then(module => ({default:module.WorkflowsPage})))
const NewWorkflowPage = lazy(() => import('./pages/NewWorkflowPage').then(module => ({default:module.NewWorkflowPage})))
const VersionsPage = lazy(() => import('./pages/VersionsPage').then(module => ({default:module.VersionsPage})))
const WorkflowVersionPage = lazy(() => import('./pages/WorkflowVersionPage').then(module => ({default:module.WorkflowVersionPage})))
const DecisionsPage = lazy(() => import('./pages/DecisionsPage').then(module => ({default:module.DecisionsPage})))
const PublicationReviewPage = lazy(() => import('./pages/PublicationReviewPage').then(module => ({default:module.PublicationReviewPage})))
const NewDecisionPage = lazy(() => import('./pages/NewDecisionPage').then(module => ({default:module.NewDecisionPage})))
const PersonalAuthoringPage = lazy(() => import('./pages/PersonalAuthoringPage').then(module => ({default:module.PersonalAuthoringPage})))
const DecisionVersionsPage = lazy(() => import('./pages/DecisionVersionsPage').then(module => ({default:module.DecisionVersionsPage})))
const DecisionVersionPage = lazy(() => import('./pages/DecisionVersionPage').then(module => ({default:module.DecisionVersionPage})))
const ExecutionsPage = lazy(() => import('./pages/ExecutionsPage').then(module => ({default:module.ExecutionsPage})))
const ProcessPage = lazy(() => import('./pages/ProcessPage').then(module => ({default:module.ProcessPage})))
const IncidentsPage = lazy(() => import('./pages/IncidentsPage').then(module => ({default:module.IncidentsPage})))
const CaseConfigurationPage = lazy(() => import('./pages/CaseConfigurationPage').then(module => ({default:module.CaseConfigurationPage})))
const CaseConfigurationAwaitingPublicationPage = lazy(() => import('./pages/CaseConfigurationPage').then(module => ({default:module.CaseConfigurationAwaitingPublicationPage})))
const CaseConfigurationDetailPage = lazy(() => import('./pages/CaseConfigurationDetailPage').then(module => ({default:module.CaseConfigurationDetailPage})))
const CaseConfigurationAuthoringPage = lazy(() => import('./pages/CaseConfigurationAuthoringPage').then(module => ({default:module.CaseConfigurationAuthoringPage})))
const BusinessCalendarsPage = lazy(() => import('./pages/BusinessCalendarsPage').then(module => ({default:module.BusinessCalendarsPage})))
const BusinessCalendarDetailPage = lazy(() => import('./pages/BusinessCalendarDetailPage').then(module => ({default:module.BusinessCalendarDetailPage})))
const EmailTemplates = lazy(() => import('../../email-template-editor/src/EmailTemplateEditorPage').then(module => ({default:module.EmailTemplateEditorPage})))
interface Props { apiClient:HostProps['apiClient']; roles:string[] }
export default function WorkbenchWorkflowRoutes({apiClient,roles}:Props) {
  const surface = useRef<HTMLDivElement>(null)
  const {pathname, search} = useLocation()
  const reference = new URLSearchParams(search)
  const fetcher = hostFetch(apiClient)
  // This module's runtime is a separate compiled copy from the Cases bundle.
  configureWorkflowPlatformRuntime({fetcher,workflowApiBasePath:'/services/workflow-platform/api/v1',caseApiBasePath:'/services/workflow-platform-cases/api/v1',notificationApiBasePath:'/services/workflow-platform-notifications/api/v1',roles})
  useLayoutEffect(() => {
    const element = surface.current!
    const resize = () => element.style.setProperty('--workspace-height',element.clientHeight+'px')
    resize(); const observer = new ResizeObserver(resize); observer.observe(element)
    return () => observer.disconnect()
  },[])
  return <div ref={surface} className="workflow-local-surface workflow-platform-root workflow-platform-embedded">
    <WorkflowNavigation><DirectoryUserNames key={pathname}><Suspense fallback={<p role="status">Loading page…</p>}><Routes>
      <Route path="/workflow/workflows" element={<WorkflowsPage />} />
      <Route path="/workflow/workflows/review" element={<PublicationReviewPage key="WORKFLOW" kind="WORKFLOW" />} />
      <Route path="/workflow/workflows/new" element={<NewWorkflowPage />} />
      <Route path="/workflow/workflows/:id/edit" element={<PersonalAuthoringPage kind="WORKFLOW" />} />
      <Route path="/workflow/workflows/:id/versions" element={<VersionsPage />} />
      <Route path="/workflow/workflows/:id/versions/:version" element={<WorkflowVersionPage />} />
      <Route path="/workflow/decisions" element={<DecisionsPage />} />
      <Route path="/workflow/decisions/review" element={<PublicationReviewPage key="DECISION" kind="DECISION" />} />
      <Route path="/workflow/decisions/new" element={<NewDecisionPage />} />
      <Route path="/workflow/decisions/:id/edit" element={<PersonalAuthoringPage kind="DECISION" />} />
      <Route path="/workflow/decisions/:id/versions" element={<DecisionVersionsPage />} />
      <Route path="/workflow/decisions/:id/versions/:version" element={<DecisionVersionPage />} />
      <Route path="/workflow/executions" element={<ExecutionsPage />} />
      <Route path="/workflow/processes/:id" element={<ProcessPage />} />
      <Route path="/workflow/dead-letters" element={<IncidentsPage />} />
      <Route path="/workflow/dead-letters/notifications" element={<Navigate to="/workflow/dead-letters" replace />} />
      <Route path="/workflow/case-configuration" element={<CaseConfigurationPage />} />
      <Route path="/workflow/case-configuration/awaiting-publication" element={<CaseConfigurationAwaitingPublicationPage />} />
      <Route path="/workflow/case-configuration/authoring" element={<CaseConfigurationAuthoringPage />} />
      <Route path="/workflow/case-configuration/:id" element={<CaseConfigurationDetailPage />} />
      <Route path="/workflow/business-calendars" element={<BusinessCalendarsPage />} />
      <Route path="/workflow/business-calendars/:id" element={<BusinessCalendarDetailPage />} />
      <Route path="/workflow/email-templates/*" element={<div className="workflow-email-route"><EmailTemplates apiBaseUrl="/services/workflow-platform-notifications/api/v1" directoryApiBaseUrl="/services/workflow-platform/api/v1" fetcher={fetcher} initialTemplateKey={reference.get('templateKey') ?? undefined} initialVersion={Number(reference.get('version')) || undefined} /></div>} />
      <Route path="*" element={<p role="alert">Workflow page not found.</p>} />
    </Routes></Suspense></DirectoryUserNames></WorkflowNavigation>
  </div>
}
