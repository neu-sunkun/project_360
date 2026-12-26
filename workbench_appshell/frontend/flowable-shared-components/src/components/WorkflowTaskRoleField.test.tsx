import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import { WorkflowTaskRoleField } from './WorkflowTaskRoleField'

afterEach(() => { cleanup(); configureWorkflowPlatformRuntime({}) })

it('lists only returned roles', async () => {
  const fetcher = vi.fn(async (_url: string) => new Response(JSON.stringify([{ code: 'pif_ops', label: 'PIF Ops' }])))
  configureWorkflowPlatformRuntime({ fetcher, workflowApiBasePath: '/api/v1' })
  const onChange = vi.fn()
  render(<WorkflowTaskRoleField value="" readOnly={false} onChange={onChange} />)

  const option = await screen.findByRole('option', { name: 'PIF Ops' })
  expect(screen.getAllByRole('option')).toEqual([option])
  const picker = screen.getByRole('combobox', { name: 'Required role' })
  expect(picker).toHaveValue('')
  fireEvent.change(picker, { target: { value: 'pif_ops' } })
  expect(onChange).toHaveBeenCalledWith('pif_ops')
  expect(fetcher.mock.calls[0]?.[0]).toBe('/api/v1/workflow-task-roles')
})

it('displays an unavailable saved role until the editor chooses a replacement', async () => {
  configureWorkflowPlatformRuntime({
    fetcher: async () => new Response(JSON.stringify([{ code: 'pif_ops', label: 'PIF Ops' }])),
    workflowApiBasePath: '/api/v1',
  })
  const onChange = vi.fn()
  render(<WorkflowTaskRoleField value="retired_ops" readOnly={false} onChange={onChange} />)

  expect(await screen.findByText('Saved role retired_ops is no longer available. Choose another role.')).toBeInTheDocument()
  const picker = screen.getByRole('combobox', { name: 'Required role' })
  expect(picker).toHaveValue('retired_ops')
  expect(screen.getByRole('option', { name: 'retired_ops (unavailable)' })).toBeDisabled()
  expect(onChange).not.toHaveBeenCalled()
  fireEvent.change(picker, { target: { value: 'pif_ops' } })
  expect(onChange).toHaveBeenCalledWith('pif_ops')
})
