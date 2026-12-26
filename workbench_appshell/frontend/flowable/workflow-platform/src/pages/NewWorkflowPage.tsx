import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { WorkflowType } from '../../../../flowable-shared-components/src/api/types'

export function NewWorkflowPage() {
  const navigate = useNavigate()
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [workflowType, setWorkflowType] = useState<WorkflowType>('MAIN')
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: React.SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    setSubmitting(true)
    setError('')
    try {
      const workflow = await api.createWorkflow({ name: name.trim(), description, workflowType })
      navigate(`/workflow/workflows/${workflow.definition.id}/edit`)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not create workflow')
    } finally {
      setSubmitting(false)
    }
  }

  const isSubmitting = submitting ? 'Creating..': 'Create blank workflow';
  return (
    <main className="page narrow responsive-page new-workflow-page">
      <div className="eyebrow">New definition</div><h1>Create workflow</h1>
      <form className="card form-card" onSubmit={submit}>
        <label>Name<input required maxLength={200} value={name} onChange={(event) => setName(event.target.value)} /></label>
        <fieldset className="workflow-type-selector"><legend>Workflow type</legend>
          <div className="workflow-type-options">
          <label className="radio workflow-type-option"><input type="radio" name="workflowType" checked={workflowType === 'MAIN'} onChange={() => setWorkflowType('MAIN')} /><span>Main workflow</span></label>
          <label className="radio workflow-type-option"><input type="radio" name="workflowType" checked={workflowType === 'REUSABLE'} onChange={() => setWorkflowType('REUSABLE')} /><span>Reusable workflow</span></label>
          </div>
        </fieldset>
        <label>Description<textarea rows={4} maxLength={2000} value={description} onChange={(event) => setDescription(event.target.value)} /></label>
        {error && <div className="alert error">{error}</div>}
        <button type="submit" className="primary-button" disabled={submitting}>{isSubmitting}</button>
      </form>
    </main>
  )
}
