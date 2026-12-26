import React from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import WorkbenchWorkflowRoutes from '../../flowable/workflow-platform/src/WorkbenchWorkflowRoutes'

createRoot(document.getElementById('root')!).render(
  <div style={{ width: '100%', height: '100dvh', container: 'workbench-ui / inline-size' }}>
    <BrowserRouter>
      <WorkbenchWorkflowRoutes roles={['workflow-publisher', 'decision-publisher']} apiClient={{
        async request({ url, method, headers, data, signal, responseType }) {
          const response = await fetch(String(url), {
            method: String(method), headers: headers as HeadersInit, body: data as string | undefined, signal: signal as AbortSignal,
          })
          return {
            status: response.status, headers: Object.fromEntries(response.headers.entries()),
            data: responseType === 'stream' ? response.body : await response.json(),
          }
        },
      }} />
    </BrowserRouter>
  </div>,
)
