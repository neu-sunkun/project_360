import axios from 'axios'
import { createRoot } from 'react-dom/client'
import { MemoryRouter } from 'react-router-dom'
import WorkbenchWorkflowRoutes from '../../flowable/workflow-platform/src/WorkbenchWorkflowRoutes'
import '../../flowable/workflow-platform/src/integration.css'
import workflowStyles from '../src/styles.css?inline'
import responsiveStyles from '../src/responsive.css?inline'
import casesStyles from '../../../mfe-cases/src/styles.css?inline'

const root = document.getElementById('root')
const params = new URLSearchParams(window.location.search)
const apiClient = axios.create({ baseURL: '/fixture-api' })
const navigate = path => { window.history.replaceState(null, '', '#' + path) }

switch (params.get('view')) {
  case 'access': {
    const { mount } = await import('../../../mfe-admin/src/entry.jsx')
    mount(root, { apiClient, navigate, pathname: '/admin/access', roles: ['superadmin'] })
    break
  }
  case 'designer': {
    const pathname = '/workflow/workflows/ab6a6f86-0e07-4810-9696-39eb30b74542/edit'
    createRoot(root).render(<MemoryRouter initialEntries={[pathname]}><WorkbenchWorkflowRoutes apiClient={apiClient} roles={['workflow-editor']} /></MemoryRouter>)
    break
  }
  case 'cases': {
    const { mount } = await import('../../../mfe-cases/src/entry')
    const pathname = params.get('admin') ? '/workflow/cases/51' : '/workflow/cases'
    mount(root, { apiClient, navigate, pathname, roles: params.get('admin') ? ['admin'] : [], styleText: workflowStyles + responsiveStyles + casesStyles })
    break
  }
}
