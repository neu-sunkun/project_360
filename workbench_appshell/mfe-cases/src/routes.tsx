import { Route, Routes } from 'react-router-dom'
import { CasesPage } from './pages/CasesPage'
import { NewCasePage } from './pages/NewCasePage'
import { CaseDetailPage } from './pages/CaseDetailPage'

export default function ModuleRoutes() {
  return <Routes>
    <Route path="/workflow/cases" element={<CasesPage />} />
    <Route path="/workflow/cases/new" element={<NewCasePage />} />
    <Route path="/workflow/cases/:id" element={<CaseDetailPage />} />
  </Routes>
}
