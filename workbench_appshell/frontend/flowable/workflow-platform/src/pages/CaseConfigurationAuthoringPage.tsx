import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { StructuredAuthoringWorkspace } from '../../../../flowable-shared-components/src/components/StructuredAuthoringWorkspace'
import { caseConfigurationAuthoring, type CaseConfigurationContent } from '../../../../flowable-shared-components/src/api/structuredAuthoring'
import { api } from '../../../../flowable-shared-components/src/api/client'
import { useQuery } from '@tanstack/react-query'

const root = '/workflow/case-configuration'
export function CaseConfigurationAuthoringPage() {
  const navigate = useNavigate()
  const [query] = useSearchParams()
  const code = query.get('code') ?? undefined
  const draftId = query.get('draft') ?? undefined
  const fromAwaiting = Boolean(draftId) && query.get('from') === 'awaiting'
  const createNew = query.get('new') === '1'
  return <StructuredAuthoringWorkspace key={JSON.stringify([code, createNew, draftId])} api={caseConfigurationAuthoring} title="Case configuration"
    resourceLabel="Request type code" resourcePattern="[A-Z0-9_]{2,40}"
    normalizeKey={value => value.toUpperCase()} initialResourceKey={code}
    startWithNew={createNew} openOnMount={Boolean(code) && !createNew} initialReviewDraftId={draftId}
    newContent={code => ({ code, name: '', description: null, workflowDefinitionKey: '',
      numberingScheme: { prefix: '', effectiveFrom: new Date().toISOString().slice(0, 10), effectiveTo: null },
      payloadFields: [] })}
    editor={props => <CaseDraftForm {...props} />}
    backLabel={fromAwaiting ? 'Back to awaiting publication' : undefined}
    onClose={() => navigate(fromAwaiting ? `${root}/awaiting-publication` : root)}
  />
}

function CaseDraftForm({ content, onChange, readOnly }: {
  content: CaseConfigurationContent
  onChange(value: CaseConfigurationContent): void
  readOnly: boolean
}) {
  const workflows = useQuery({ queryKey: ['case-authoring-published-workflows'], queryFn: () => api.workflowCatalog(), enabled: !readOnly })
  const [fieldEdit, setFieldEdit] = useState<{ text: string; fields: string[] }>()
  const fieldsText = !readOnly && fieldEdit && fieldEdit.fields === content.payloadFields
    ? fieldEdit.text
    : content.payloadFields?.join('\n') ?? ''
  const updateFields = (text: string) => {
    const fields = text.split('\n').map(line => line.trim()).filter(Boolean)
    setFieldEdit({ text, fields })
    onChange({ ...content, payloadFields: fields })
  }
  const scheme = content.numberingScheme ?? { prefix: '', effectiveFrom: '', effectiveTo: null }
  const updateScheme = (fields: Partial<typeof scheme>) => onChange({ ...content, numberingScheme: { ...scheme, ...fields } })
  return <section className="card configuration-form" aria-label="Saved case configuration">
    <div className="form-grid">
      <label>Request type code<input value={content.code} readOnly /></label>
      <label>Name<input maxLength={160} value={content.name ?? ''} readOnly={readOnly} onChange={event => onChange({ ...content, name: event.target.value })} /></label>
      {readOnly
        ? <label>Published main workflow<input value={content.workflowDefinitionKey ?? ''} readOnly /></label>
        : <label>Published main workflow<select value={content.workflowDefinitionKey ?? ''} onChange={event => onChange({ ...content, workflowDefinitionKey: event.target.value })}>
          <option value="">Choose a published main workflow</option>
          {content.workflowDefinitionKey && !workflows.data?.some(workflow => workflow.workflowKey === content.workflowDefinitionKey)
            && <option value={content.workflowDefinitionKey}>{content.workflowDefinitionKey}</option>}
          {workflows.data?.map(workflow => <option key={workflow.workflowDefinitionId} value={workflow.workflowKey}>{workflow.workflowName} · V{workflow.version}</option>)}
        </select></label>}
      <label>Prefix<input maxLength={5} pattern="[A-Z0-9]{1,5}" value={scheme.prefix ?? ''} readOnly={readOnly} onChange={event => updateScheme({ prefix: event.target.value.toUpperCase() })} /><small>1–5 uppercase letters or numbers.</small></label>
      <label>Effective from<input type="date" value={scheme.effectiveFrom ?? ''} readOnly={readOnly} onChange={event => updateScheme({ effectiveFrom: event.target.value || null })} /></label>
      <label>Effective to<input type="date" value={scheme.effectiveTo ?? ''} readOnly={readOnly} onChange={event => updateScheme({ effectiveTo: event.target.value || null })} /></label>
    </div>
    <label>Description<textarea rows={3} maxLength={1000} value={content.description ?? ''} readOnly={readOnly} onChange={event => onChange({ ...content, description: event.target.value })} /></label>
    <label>
      <span id="case-data-fields-label">Case data fields</span>
      <textarea rows={4} value={fieldsText} readOnly={readOnly} spellCheck={false}
        aria-labelledby="case-data-fields-label" aria-describedby="case-data-fields-hint"
        onChange={event => updateFields(event.target.value)} />
      <small id="case-data-fields-hint">
        {content.payloadFields == null && <><strong>Unchanged</strong>. </>}
        {readOnly ? 'Cases may contain only the defined fields.' :
          'Enter one name per line. Cases may contain only these fields. An empty list accepts no case data.'}
      </small>
    </label>
    {workflows.error && <p role="alert">{workflows.error.message}</p>}
    <p>Routing changes apply to new cases. To create a new prefix version, choose an effective date after the latest prefix version’s start date.</p>
  </section>
}
