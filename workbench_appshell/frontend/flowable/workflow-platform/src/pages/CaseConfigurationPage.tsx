import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { caseConfigurationAuthoring, type StructuredAccess } from '../../../../flowable-shared-components/src/api/structuredAuthoring'
import { awaitingPublicationStatus } from '../../../../flowable-shared-components/src/components/awaitingPublicationStatus'
import { StructuredAuthoringPermissions } from '../../../../flowable-shared-components/src/components/StructuredAuthoringWorkspace'
import { StructuredAwaitingPublication, useStructuredAwaitingCount } from '../../../../flowable-shared-components/src/components/StructuredAwaitingPublication'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { NumberingScheme, RequestType, WorkflowCatalogItem } from '../../../../flowable-shared-components/src/api/types'
import { FeedbackNotice } from '../../../../flowable-shared-components/src/components/FeedbackNotice'
import { CatalogSearch, type CatalogFilters } from '../components/CatalogSearch'
import './caseConfigurationActions.css'

const today = new Date().toISOString().slice(0, 10)
const root = '/workflow/case-configuration'

export function CaseConfigurationAwaitingPublicationPage() {
  const navigate = useNavigate()
  return <StructuredAuthoringPermissions api={caseConfigurationAuthoring}>{() =>
    <StructuredAwaitingPublication api={caseConfigurationAuthoring} resourceLabel="Request type"
      onReview={draft => navigate(`${root}/authoring?draft=${encodeURIComponent(draft.id)}&from=awaiting`)}
      onBack={() => navigate(root, { replace: true })} />
  }</StructuredAuthoringPermissions>
}

export function CaseConfigurationPage() {
  return <StructuredAuthoringPermissions api={caseConfigurationAuthoring}>{access =>
    <CaseConfigurationCatalogue access={access} />
  }</StructuredAuthoringPermissions>
}

function CaseConfigurationCatalogue({ access }: { access?: StructuredAccess }) {
  const awaiting = useStructuredAwaitingCount(caseConfigurationAuthoring)
  const [requestTypes, setRequestTypes] = useState<RequestType[]>([])
  const [search, setSearch] = useState<CatalogFilters>({ name: '', status: '' })
  const [workflows, setWorkflows] = useState<WorkflowCatalogItem[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const [types, catalog] = await Promise.all([api.listRequestTypes(), api.workflowCatalog()])
      setRequestTypes(types)
      setWorkflows(catalog)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not load case configuration')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => { void load() }, [load])

  const rows = useMemo(() => requestTypes.flatMap((requestType) =>
    requestType.numberingSchemes.map((scheme) => ({ requestType, scheme }))), [requestTypes])
  const rowStatus = (code: string, scheme: NumberingScheme) =>
    awaiting.keys?.has(code) ? awaitingPublicationStatus : configurationStatus(scheme)
  const statuses: string[] = [...new Set(rows.map(({ requestType, scheme }) => rowStatus(requestType.code, scheme)))].sort()
  const activeStatus = statuses.includes(search.status) ? search.status : ''
  const visibleRows = rows.filter(({ requestType, scheme }) =>
    (requestType.name.toLowerCase().includes(search.name) || requestType.code.toLowerCase().includes(search.name))
    && (!activeStatus || rowStatus(requestType.code, scheme) === activeStatus))

  return <main className="page responsive-page configuration-page">
    <div className="page-heading configuration-sticky-heading">
      <div><div className="eyebrow">Administration</div><h1>Case configuration</h1><p>View published routing and numbering and manage personal drafts.</p></div>
      <div className="configuration-entry-actions">
          {access?.editor && <>
            <Link className="primary-button" to="/workflow/case-configuration/authoring?new=1">Create configuration</Link>
            <Link className="link-button" to="/workflow/case-configuration/authoring">My drafts</Link>
          </>}
          {awaiting.canPublish && <Link className="primary-button" to={`${root}/awaiting-publication`}>
            Awaiting Publication{awaiting.total !== undefined && ` (${awaiting.total})`}
          </Link>}
      </div>
    </div>

    <FeedbackNotice type="error" message={error} onDismiss={() => setError('')} />
    <CatalogSearch nameLabel="Request Type" statuses={statuses} onSearch={setSearch} />

    <div className="workflow-table responsive-data-list configuration-table" role="table" aria-label="Case prefix configurations" tabIndex={0}>
      <div className="table-row table-head" role="row">
        <span role="columnheader">Request type</span><span role="columnheader">Prefix</span>
        <span role="columnheader">Version</span><span role="columnheader">Effective period</span>
        <span role="columnheader">Status</span><span role="columnheader">Workflow</span>
        <span role="columnheader">Action</span>
      </div>
      {visibleRows.map(({ requestType, scheme }) => <ConfigurationRow
        key={scheme.id}
        requestType={requestType}
        scheme={scheme}
        status={rowStatus(requestType.code, scheme)}
        workflow={workflows.find((item) => item.workflowKey === requestType.workflowDefinitionKey)}
      />)}
      {loading && rows.length === 0 && <div className="loading">Loading configurations…</div>}
      {!loading && rows.length === 0 && <div className="empty-state">No request types configured.</div>}
      {!loading && rows.length > 0 && visibleRows.length === 0 && <div className="empty-state" role="status">No configurations match your search.</div>}
    </div>

  </main>
}

function ConfigurationRow({ requestType, scheme, status, workflow }: Readonly<{
  requestType: RequestType
  scheme: NumberingScheme
  status: string
  workflow?: WorkflowCatalogItem
}>) {
  return <div className="table-row" role="row">
    <span role="cell" data-label="Request type"><strong>{requestType.name}</strong><small>{requestType.code}</small></span>
    <span role="cell" data-label="Prefix"><strong>{scheme.prefix}</strong><small>{scheme.prefix}-YYYYMM-0000001</small></span>
    <span role="cell" data-label="Version"><strong>V{scheme.version}</strong></span>
    <span role="cell" data-label="Effective period"><strong>{formatDate(scheme.effectiveFrom)}</strong><small>to {scheme.effectiveTo ? formatDate(scheme.effectiveTo) : 'open ended'}</small></span>
    <span role="cell" data-label="Status"><span className={`badge ${status.toLowerCase()}`}>{status}</span></span>
    <span role="cell" data-label="Workflow"><strong>{workflow?.workflowName || requestType.workflowDefinitionKey}</strong><small>{workflow ? `V${workflow.version} · ${workflow.workflowKey}` : requestType.workflowDefinitionKey}</small></span>
    <span className="row-actions configuration-row-actions" role="cell" data-label="Action"><Link className="primary-button compact-button" to={`/workflow/case-configuration/${requestType.id}`}>Open</Link></span>
  </div>
}

function formatDate(value: string) {
  return new Date(`${value}T00:00:00`).toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' })
}

function configurationStatus(scheme: NumberingScheme) {
  return scheme.effectiveFrom > today ? 'Future' : scheme.effectiveTo && scheme.effectiveTo < today ? 'Expired' : 'Active'
}
