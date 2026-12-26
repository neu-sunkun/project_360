import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BpmnReadOnlyViewer } from './BpmnReadOnlyViewer'

const viewer = vi.hoisted(() => {
  const listeners = new Map<string, (event: Record<string, unknown>) => void>()
  return {
    importXML: vi.fn().mockResolvedValue({}),
    destroy: vi.fn(),
    resized: vi.fn(),
    zoom: vi.fn(),
    toggleNavigation: vi.fn(),
    listeners,
    options: undefined as unknown,
    eventBus: {
      on: vi.fn((event: string, priorityOrCallback: number | ((payload: Record<string, unknown>) => void), callback?: (payload: Record<string, unknown>) => void) => listeners.set(event, typeof priorityOrCallback === 'number' ? callback! : priorityOrCallback)),
      off: vi.fn((event: string) => listeners.delete(event)),
    },
  }
})

vi.mock('bpmn-js/lib/NavigatedViewer', () => ({
  default: class {
    constructor(options: unknown) { viewer.options = options }
    importXML = viewer.importXML
    destroy = viewer.destroy
    get = (service: string) => service === 'eventBus'
      ? viewer.eventBus
      : service === 'zoomScroll' ? { toggle: viewer.toggleNavigation }
      : { resized: viewer.resized, zoom: viewer.zoom }
  },
}))

describe('published BPMN viewer', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    viewer.listeners.clear()
    viewer.importXML.mockResolvedValue({})
    viewer.zoom.mockReset().mockReturnValue(1)
  })
  afterEach(() => vi.unstubAllGlobals())

  it('opens the current version without exposing editing', async () => {
    const onError = vi.fn()
    const xml = `<?xml version="1.0"?><bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"><bpmn:process id="current" /></bpmn:definitions>`
    const view = render(<BpmnReadOnlyViewer xml={xml} onError={onError} />)

    await waitFor(() => expect(viewer.importXML).toHaveBeenCalledOnce())
    expect(viewer.importXML.mock.calls[0][0]).toContain('bpmndi:BPMNDiagram')
    expect(viewer.options).toMatchObject({ moddleExtensions: { app: expect.any(Object) } })
    expect(viewer.resized).toHaveBeenCalled()
    expect(viewer.zoom).toHaveBeenCalledWith('fit-viewport', { x: 0, y: 0 })
    expect(screen.getByRole('group', { name: 'Diagram zoom controls' })).toBeInTheDocument()
    expect(viewer.options).toMatchObject({ zoomScroll: { enabled: false } })
    expect(viewer.listeners.get('element.mousedown')?.({})).toBe(false)
    expect(viewer.listeners.get('keyboard.keydown')?.({})).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: 'Zoom in' }))
    expect(viewer.zoom).toHaveBeenLastCalledWith(1.15)
    expect(viewer.toggleNavigation).toHaveBeenLastCalledWith(true)
    expect(viewer.options).toMatchObject({ zoomScroll: { enabled: true } })
    expect(viewer.listeners.get('element.mousedown')?.({})).toBeUndefined()
    expect(viewer.listeners.get('keyboard.keydown')?.({})).toBeUndefined()
    fireEvent.click(screen.getByRole('button', { name: 'Fit' }))
    expect(viewer.zoom).toHaveBeenLastCalledWith('fit-viewport', { x: 0, y: 0 })
    expect(viewer.toggleNavigation).toHaveBeenLastCalledWith(false)
    expect(viewer.options).toMatchObject({ zoomScroll: { enabled: false } })
    expect(viewer.listeners.get('element.mousedown')?.({})).toBe(false)
    expect(onError).not.toHaveBeenCalled()
    view.unmount()
    expect(viewer.destroy).toHaveBeenCalled()
  })

  it('refits when the visible canvas changes size, preserving manual zoom until Fit is chosen', async () => {
    let resize!: ResizeObserverCallback
    const disconnect = vi.fn()
    vi.stubGlobal('ResizeObserver', class {
      constructor(callback: ResizeObserverCallback) { resize = callback }
      observe = vi.fn()
      disconnect = disconnect
    })
    const view = render(<BpmnReadOnlyViewer xml="<definitions />" onError={vi.fn()} />)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Fit' })).toBeEnabled())
    viewer.zoom.mockClear()
    act(() => resize([], {} as ResizeObserver))
    expect(viewer.zoom).toHaveBeenCalledWith('fit-viewport', { x: 0, y: 0 })
    fireEvent.click(screen.getByRole('button', { name: 'Zoom in' }))
    viewer.zoom.mockClear()
    act(() => resize([], {} as ResizeObserver))
    expect(viewer.zoom).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Fit' }))
    viewer.zoom.mockClear()
    act(() => resize([], {} as ResizeObserver))
    expect(viewer.zoom).toHaveBeenCalledWith('fit-viewport', { x: 0, y: 0 })
    view.unmount()
    expect(disconnect).toHaveBeenCalledOnce()
  })

  it('decreases rather than increases the scale of a large fitted workflow', async () => {
    render(<BpmnReadOnlyViewer xml="<definitions />" onError={vi.fn()} />)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Zoom out' })).toBeEnabled())
    viewer.zoom.mockReturnValue(0.08)
    fireEvent.click(screen.getByRole('button', { name: 'Zoom out' }))
    const scale = viewer.zoom.mock.lastCall?.[0]
    expect(scale).toBeGreaterThan(0)
    expect(scale).toBeLessThan(0.08)
    expect(viewer.toggleNavigation).toHaveBeenLastCalledWith(true)
  })

  it('shows selected node settings as read-only details', async () => {
    render(<BpmnReadOnlyViewer xml={'<definitions />'} onError={vi.fn()} />)
    await waitFor(() => expect(viewer.listeners.has('selection.changed')).toBe(true))

    const values: Record<string, unknown> = {
      'app:assignee': '${approverUser}',
      'app:candidateGroup': '',
      'app:formKey': 'managerApprovalForm',
      'app:dueDate': 'P2D',
      'app:priority': '60',
    }
    act(() => viewer.listeners.get('selection.changed')?.({
      newSelection: [{
        id: 'approvalTask',
        type: 'bpmn:UserTask',
        businessObject: {
          $type: 'bpmn:UserTask',
          id: 'approvalTask',
          name: 'Manager approval',
          get: (name: string) => values[name],
        },
      }],
    }))

    expect(screen.getByText('Approval task', { selector: '.element-type' })).toBeInTheDocument()
    expect(screen.getByText('approvalTask')).toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveValue('Manager approval')
    expect(screen.getByLabelText('Assignee')).toHaveValue('${approverUser}')
    expect(screen.getByLabelText('Form key')).toHaveValue('managerApprovalForm')
    expect(screen.getByLabelText('Name')).toHaveAttribute('readonly')
    expect(screen.getByLabelText('Assignee')).toHaveAttribute('readonly')
  })

  it('shows the pinned reminder design settings in the published viewer', async () => {
    render(<BpmnReadOnlyViewer xml={'<definitions />'} onError={vi.fn()} businessCalendars={[{
      id: 7, code: 'CAL-000007', name: 'Singapore', timeZone: 'Asia/Singapore',
      latestPublishedVersion: 4, createdAt: '2026-09-01T00:00:00Z', updatedAt: '2026-09-01T00:00:00Z',
    }]} />)
    await waitFor(() => expect(viewer.listeners.has('selection.changed')).toBe(true))
    const values: Record<string, unknown> = {
      'app:action': 'SEND_REMINDER',
      'app:reminderCalendarId': '7',
      'app:reminderCalendarCode': 'CAL-000007',
      'app:reminderBusinessDays': '3',
      'app:reminderLocalTime': '09:00',
      'app:notificationTo': '${approverEmail}',
      'app:notificationSubject': 'Reminder for ${caseNumber}',
      'app:notificationBody': 'Please review ${caseNumber}',
    }
    act(() => viewer.listeners.get('selection.changed')?.({
      newSelection: [{
        id: 'reminder', type: 'bpmn:BoundaryEvent',
        businessObject: { $type: 'bpmn:BoundaryEvent', id: 'reminder', name: 'Reminder', get: (name: string) => values[name] },
      }],
    }))

    expect(screen.getByText('Reminder notification')).toBeInTheDocument()
    expect(screen.getByLabelText('Business Calendar')).toHaveValue('7')
    expect(screen.getByLabelText('Business days')).toHaveValue(3)
    expect(screen.getByLabelText('Local send time')).toHaveValue('09:00')
    expect(screen.getByText('Legacy inline notification. New workflow versions must select a shared template.')).toBeInTheDocument()
    expect(screen.getByText('${approverEmail}')).toBeInTheDocument()
    expect(screen.getByLabelText('Business Calendar')).toBeDisabled()
  })

  it('shows the exact shared notification template version and preview', async () => {
    render(<BpmnReadOnlyViewer
      xml={'<definitions />'}
      onError={vi.fn()}
      notificationTemplates={[{
        key: 'workflow.approval-reminder', latestVersion: 3,
        description: 'Approval reminder', updatedAt: '2026-09-24T00:00:00Z',
      }]}
      notificationTemplateVersions={[{
        key: 'workflow.approval-reminder', version: 3, channel: 'EMAIL',
        description: 'Approval reminder', subject: 'Approval pending for {{caseNumber}}',
        textBody: 'Please review {{caseNumber}}.', createdBy: 'admin',
        createdAt: '2026-09-24T00:00:00Z',
      }]}
    />)
    await waitFor(() => expect(viewer.listeners.has('selection.changed')).toBe(true))
    const values: Record<string, unknown> = {
      'app:action': 'SEND_NOTIFICATION',
      'app:notificationTemplateKey': 'workflow.approval-reminder',
      'app:notificationTemplateVersion': '3',
      'app:notificationTo': '${approverEmail}',
      'app:notificationGroups': '',
      'app:notificationDataMappings': '[{"source":"${caseNumber}","target":"caseNumber"}]',
    }
    act(() => viewer.listeners.get('selection.changed')?.({
      newSelection: [{
        id: 'notify', type: 'bpmn:ServiceTask',
        businessObject: { $type: 'bpmn:ServiceTask', id: 'notify', name: 'Notify approver', get: (name: string) => values[name] },
      }],
    }))

    expect(screen.getByLabelText('Shared notification template')).toHaveValue('workflow.approval-reminder')
    expect(screen.getByLabelText('Template version')).toHaveValue('3')
    expect(screen.getByText('Approval pending for {{caseNumber}}')).toBeInTheDocument()
    expect(screen.getByText('Please review {{caseNumber}}.')).toBeInTheDocument()
    expect(screen.getByLabelText('Recipient email or expression')).toHaveValue('${approverEmail}')
    expect(screen.getByLabelText('Shared notification template')).toBeDisabled()
  })
})
