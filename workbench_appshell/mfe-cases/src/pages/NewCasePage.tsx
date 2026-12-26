import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { api } from '../../../frontend/flowable-shared-components/src/api/client'
import type { RequestType } from '../../../frontend/flowable-shared-components/src/api/types'
import { caseRequestMessage } from '../caseMessages'

export function NewCasePage() {
  const navigate = useNavigate()
  const [requestTypes, setRequestTypes] = useState<RequestType[]>([])
  const [requestTypeCode, setRequestTypeCode] = useState('')
  const [payload, setPayload] = useState('{}')
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const allowedFields = requestTypes.find(item => item.code === requestTypeCode)?.payloadFields ?? []

  useEffect(() => { api.listRequestTypes().then((items) => {
    const active = items.filter((item) => item.active)
    setRequestTypes(active)
    if (active[0]) setRequestTypeCode(active[0].code)
  }).catch((reason: unknown) => setError(caseRequestMessage(reason, "We couldn't load the request types. Please contact support if the issue continues."))) }, [])

  async function submit(event: React.FormEvent) {
    event.preventDefault(); setError(''); setSubmitting(true)
    let parsed: Record<string, unknown>
    try {
      parsed = JSON.parse(payload) as Record<string, unknown>
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('Invalid case data')
    } catch {
      setError('Please enter valid case data as a JSON object, for example {}.')
      setSubmitting(false)
      return
    }
    try {
      await api.createCase({ requestTypeCode, payload: parsed })
      navigate('/workflow/cases')
    } catch (reason) {
      setError(caseRequestMessage(reason, "We couldn't confirm your submission. Please check the case list before submitting again. If the issue continues, contact support."))
    } finally { setSubmitting(false) }
  }

  return <main className="page narrow">
    <Link className="back-link" to="/workflow/cases">← Cases</Link>
    <div className="eyebrow">New submission</div><h1>Create case</h1>
    <p>Select the business request type. Workflow routing and numbering are applied by the Case API.</p>
    <form className="card form-card" onSubmit={submit}>
      <label>Request type<select required value={requestTypeCode} onChange={(event) => setRequestTypeCode(event.target.value)}>
        {requestTypes.map((item) => <option key={item.id} value={item.code}>{item.name} ({item.code})</option>)}
      </select><small>The workflow is intentionally not selectable on this form.</small></label>
      <label>
        <span id="case-data-json-label">Case data (JSON)</span>
        <textarea rows={10} value={payload} onChange={(event) => setPayload(event.target.value)} spellCheck={false}
          aria-labelledby="case-data-json-label" aria-describedby={requestTypeCode ? 'allowed-case-fields' : undefined} />
        {requestTypeCode && <small id="allowed-case-fields" style={{ overflowWrap: 'anywhere' }}>
          {allowedFields.length ? `Allowed case data fields: ${allowedFields.join(', ')}`
            : 'No case data fields are defined for this request type'}
        </small>}
      </label>
      {error && <div className="alert error" role="alert">{error}</div>}
      <button type="submit" className="primary-button" disabled={submitting || !requestTypeCode}>{submitting ? 'Submitting…' : 'Create and start workflow'}</button>
    </form>
  </main>
}
