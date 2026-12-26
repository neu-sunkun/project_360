import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { Link, MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import { afterEach, expect, it } from 'vitest'
import { WorkflowBackLink, WorkflowNavigation } from './WorkflowBackLink'

afterEach(cleanup)
const root = '/workflow/workflows'
const published = `${root}/example/versions/3?from=workflows`
const editor = `${root}/example/edit`

function NavigationControls() {
  const location = useLocation()
  const navigate = useNavigate()
  return <><output aria-label="Current page">{location.pathname + location.search + location.hash}</output>
    <button onClick={() => navigate(1)}>Browser forward</button>
    <button onClick={() => navigate('?panel=history')}>Change panel</button>
    <button onClick={() => navigate(editor, { replace: true })}>Replace with editor</button></>
}
function mount(initial = root) {
  render(<MemoryRouter initialEntries={[initial]}><WorkflowNavigation><NavigationControls /><Routes>
    <Route path={root} element={<Link to={published}>Open published workflow</Link>} />
    <Route path={`${root}/review`} element={<Link to={`${editor}?tab=publish`}>Review workflow</Link>} />
    <Route path={`${root}/:id/versions/:version`} element={<><Link to={editor}>Edit workflow</Link><WorkflowBackLink to={root}>← Catalogue fallback</WorkflowBackLink></>} />
    <Route path={`${root}/:id/edit`} element={<WorkflowBackLink to={root}>← Catalogue fallback</WorkflowBackLink>} />
    <Route path="/outside" element={<Link to={editor}>Open editor</Link>} />
  </Routes></WorkflowNavigation></MemoryRouter>)
}

it('names the editor return link after the awaiting-publication list', () => {
  mount(`${root}/review`)
  fireEvent.click(screen.getByRole('link', { name: 'Review workflow' }))
  const back = screen.getByRole('link', { name: '← Awaiting publication' })
  expect(back).toHaveAttribute('href', `${root}/review`)
  fireEvent.click(back)
  expect(screen.getByRole('link', { name: 'Review workflow' })).toBeInTheDocument()
})

it('returns editor to its published view, then the catalogue, without bouncing forward', () => {
  mount()
  fireEvent.click(screen.getByRole('link', { name: 'Open published workflow' }))
  fireEvent.click(screen.getByRole('link', { name: 'Edit workflow' }))
  const back = screen.getByRole('link', { name: '← Workflow version' })
  expect(back).toHaveAttribute('href', published)
  fireEvent.click(back)
  expect(screen.getByLabelText('Current page')).toHaveTextContent(published)
  fireEvent.click(screen.getByRole('link', { name: '← Workflows' }))
  expect(screen.getByRole('link', { name: 'Open published workflow' })).toBeInTheDocument()
})

it('retains the originating page query and fragment', () => {
  const origin = `${root}?type=REUSABLE&status=PUBLISHED#results`
  mount(origin)
  fireEvent.click(screen.getByRole('link', { name: 'Open published workflow' }))
  expect(screen.getByRole('link', { name: '← Workflows' })).toHaveAttribute('href', origin)
  fireEvent.click(screen.getByRole('link', { name: '← Workflows' }))
  expect(screen.getByLabelText('Current page')).toHaveTextContent(origin)
})

it('skips same-page query changes when returning to the previous screen', () => {
  mount()
  fireEvent.click(screen.getByRole('link', { name: 'Open published workflow' }))
  fireEvent.click(screen.getByRole('link', { name: 'Edit workflow' }))
  fireEvent.click(screen.getByRole('button', { name: 'Change panel' }))
  expect(screen.getByRole('link', { name: '← Workflow version' })).toHaveAttribute('href', published)
  fireEvent.click(screen.getByRole('link', { name: '← Workflow version' }))
  expect(screen.getByLabelText('Current page')).toHaveTextContent(published)
  fireEvent.click(screen.getByRole('button', { name: 'Browser forward' }))
  expect(screen.getByRole('link', { name: '← Workflow version' })).toHaveAttribute('href', published)
})

it('keeps the original predecessor across a replace redirect', () => {
  mount()
  fireEvent.click(screen.getByRole('link', { name: 'Open published workflow' }))
  fireEvent.click(screen.getByRole('button', { name: 'Replace with editor' }))
  expect(screen.getByRole('link', { name: '← Workflows' })).toHaveAttribute('href', root)
  fireEvent.click(screen.getByRole('link', { name: '← Workflows' }))
  expect(screen.getByRole('link', { name: 'Open published workflow' })).toBeInTheDocument()
})

it('uses a safe fallback on direct links without following caller-supplied return URLs', () => {
  mount(`${editor}?returnTo=https%3A%2F%2Fexample.com`)
  expect(screen.getByRole('link', { name: '← Catalogue fallback' })).toHaveAttribute('href', root)
})

it('does not send Back outside the Workflow module', () => {
  mount('/outside')
  fireEvent.click(screen.getByRole('link', { name: 'Open editor' }))
  expect(screen.getByRole('link', { name: '← Catalogue fallback' })).toHaveAttribute('href', root)
})
