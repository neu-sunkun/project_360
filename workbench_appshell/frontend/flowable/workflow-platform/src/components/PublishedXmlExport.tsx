import { useState } from 'react'
import { QueryClient, QueryClientProvider, useMutation } from '@tanstack/react-query'
import { authoringApi } from '../../../../flowable-shared-components/src/api/client'
import type { AuthoringKind } from '../../../../flowable-shared-components/src/api/authoringTypes'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

export function PublishedXmlExport(props: { kind: AuthoringKind; id: string; version: number }) {
  const [client] = useState(() => new QueryClient())
  const roles = workflowPlatformRuntime().roles
  const prefix = props.kind === 'DECISION' ? 'decision' : 'workflow'
  // Decision XML export remains implemented; its UI is temporarily hidden.
  if (props.kind === 'DECISION') return null
  if (!roles.some(role => role === `${prefix}-editor` || role === `${prefix}-publisher`)) return null
  return <QueryClientProvider client={client}><ExportButton {...props} /></QueryClientProvider>
}
function ExportButton({ kind, id, version }: { kind: AuthoringKind; id: string; version: number }) {
  const exportXml = useMutation({ mutationFn: async () => {
    const result = await authoringApi.exportPublished(kind, id, version)
    const url = URL.createObjectURL(new Blob([result.content], { type: 'application/xml;charset=utf-8' }))
    const link = document.createElement('a');link.href = url;link.download = result.filename
    document.body.append(link);link.click();link.remove();URL.revokeObjectURL(url)
  } })
  return <><button disabled={exportXml.isPending} onClick={() => exportXml.mutate()}>Export XML V{version}</button>{exportXml.error && <span role="alert">{exportXml.error.message}</span>}</>
}
