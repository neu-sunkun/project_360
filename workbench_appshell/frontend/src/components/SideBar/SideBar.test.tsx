import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import SideBar from './SideBar'

const modules = [
  { key: 'cases', path: '/workflow/cases', label: 'Cases', abbr: 'CS', group: 'Workflow' },
  { key: 'admin-processes', path: '/workflow/processes', label: 'Process Execution', abbr: 'EX',
    group: 'Administration', showInNavigation: false },
  { key: 'admin-executions', path: '/workflow/executions', label: 'Execution Monitor', abbr: 'EM', group: 'Administration' },
]

afterEach(() => { cleanup(); sessionStorage.clear() })

it('hides Process Execution but keeps the other sidebar links', () => {
  render(<MemoryRouter><SideBar modules={modules} /></MemoryRouter>)
  expect(screen.queryByRole('link', { name: /Process Execution/ })).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: /Cases/ })).toHaveAttribute('href', '/workflow/cases')
  expect(screen.getByRole('link', { name: /Execution Monitor/ })).toHaveAttribute('href', '/workflow/executions')
})

it('does not show a previously saved Process Execution shortcut in Recent', () => {
  sessionStorage.setItem('wb_recent_modules', JSON.stringify([
    { path: '/workflow/processes', label: 'Process Execution' },
  ]))
  render(<MemoryRouter initialEntries={['/workflow/processes']}><SideBar modules={modules} /></MemoryRouter>)
  expect(screen.queryByRole('link', { name: /Process Execution/ })).not.toBeInTheDocument()
  expect(screen.queryByText('Recent')).not.toBeInTheDocument()
})

it('does not add a hidden Process Execution route to Recent when opened directly', () => {
  render(<MemoryRouter initialEntries={['/workflow/processes']}><SideBar modules={modules} /></MemoryRouter>)
  expect(sessionStorage.getItem('wb_recent_modules')).toBeNull()
  expect(screen.queryByText('Process Execution')).not.toBeInTheDocument()
})
