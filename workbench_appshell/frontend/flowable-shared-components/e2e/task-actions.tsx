import React from 'react'
import { createRoot } from 'react-dom/client'
import { ApprovalTestPanel } from '../src/components/ApprovalTestPanel'
import { CaseTaskAssignee } from '../src/components/CaseTaskAssignee'
import { configureWorkflowPlatformRuntime } from '../src/platform/runtime'
import type { WorkflowTask } from '../src/api/types'
import '../src/styles.css'
import '../src/responsive.css'

configureWorkflowPlatformRuntime({ workflowApiBasePath: '/fixture-api' })
const task: WorkflowTask = await fetch('/fixture-api/task').then(response => response.json())
function TaskActions() {
  const [changes, setChanges] = React.useState(0)
  const onChanged = () => setChanges(value => value + 1)
  return <main className="workflow-platform-root">
    <h1>Case task permissions</h1>
    <ApprovalTestPanel tasks={[task]} allowTestClaim={false} onChanged={onChanged} />
    <CaseTaskAssignee task={task} onChanged={onChanged} />
    <output aria-label="Completed changes">{changes}</output>
  </main>
}
createRoot(document.getElementById('root')!).render(<TaskActions />)
