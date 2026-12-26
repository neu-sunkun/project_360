import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'

export function NewDecisionPage() {
  const navigate = useNavigate(); const [name, setName] = useState('')
  const [description, setDescription] = useState(''); const [error, setError] = useState(''); const [busy, setBusy] = useState(false)
  async function submit(event: React.SyntheticEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError('')
    try {
      const decision = await api.createDecision({ name, description }); navigate(`/workflow/decisions/${decision.definition.id}/edit`)
    }
    catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not create decision')
    }
    finally {
      setBusy(false)
    }
  }
  return <main className="page narrow">
      <div className="eyebrow">New reusable decision</div>
      <h1>Create decision</h1>
      <form className="card form-card" onSubmit={submit}>
        <label>Name<input required maxLength={200} value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>Description<textarea rows={4} maxLength={2000} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
        {error && <div className="alert error">{error}</div>}
        <button type="submit" className="primary-button" disabled={busy}>{busy ? 'Creating…' : 'Create blank Decision Table'}</button>
      </form>
    </main>
}
