import {lazy,Suspense} from "react";
const WorkflowPages=lazy(()=>import("../../flowable/workflow-platform/src/WorkbenchWorkflowRoutes"));
const DailyProcessing = lazy(() => import("./DailyProcessing"));
import "../../flowable/workflow-platform/src/integration.css";
import { Navigate, useLocation, useNavigate, useOutletContext } from "react-router-dom";
import { Construction } from "lucide-react";
import FederatedModule from "../modules/FederatedModule";
import "./ModulePage.css";

// modules.json is a flat list (grouped for display via groupModules.js,
// not nested) - find the entry whose `path` the current URL falls under.
// Longest-matching path wins so e.g. "/orders/pif-review" beats a hypothetical
// "/orders" parent entry.
function findModule(modules, pathname) {
  let best = null;
  for (const m of modules) {
    if (m.path && (pathname === m.path || pathname.startsWith(m.path + "/"))) {
      if (!best || m.path.length > best.path.length) best = m;
    }
  }
  return best;
}

export default function ModulePage() {
  const location = useLocation();
  const navigate = useNavigate();
  const { apiClient, roles, modules } = useOutletContext();
  const module = findModule(modules || [], location.pathname);

  if (location.pathname === "/workflow") return <Navigate to="/workflow/cases" replace />;

  if (!module) {
    return (
      <div>
        <h2 style={{ marginTop: 0 }}>{location.pathname}</h2>
        <p style={{ color: "#9a9ab0" }}>No module is registered for this path.</p>
      </div>
    );
  }

  if (module.type === "local" && module.appId === "workflow-platform") return <Suspense fallback={<p role="status">Loading Workflow…</p>}><WorkflowPages apiClient={apiClient} roles={roles}/></Suspense>;
  if (module.type === "local" && module.appId === "daily-processing") {
    return <Suspense fallback={<p role="status">Loading Daily Processing…</p>}><DailyProcessing apiClient={apiClient}/></Suspense>;
  }

  if (module.type === "federated") {
    // A previous remote may leave an attached ShadowRoot. Replace its host on
    // module changes so a light-DOM remote is never hidden behind that surface.
    return <FederatedModule key={module.key} moduleKey={module.key} basePath={module.path} manifestUrl={module.manifestUrl} apiClient={apiClient} roles={roles}
      pathname={location.pathname + (module.key === "cases" ? location.search + location.hash : "")} navigate={navigate} fullHeight={module.key === "cases"} />;
  }

  // internal / workflow / microservice modules without a bespoke screen
  // yet still land here as a placeholder.
  return (
    <div className="wb-module-placeholder">
      <header className="wb-module-placeholder__header">
        <p className="wb-module-placeholder__eyebrow">Workbench module</p>
        <h2>{module.label}</h2>
      </header>
      <section className="wb-module-placeholder__card" aria-labelledby="wb-coming-soon-title">
        <div className="wb-module-placeholder__content">
          <div className="wb-module-placeholder__icon" aria-hidden="true">
            <Construction size={32} strokeWidth={1.5} />
          </div>
          <span className="wb-module-placeholder__badge">Coming soon</span>
          <h3 id="wb-coming-soon-title">Feature Coming Soon</h3>
          <p className="wb-module-placeholder__description">This module is planned for a future release.</p>
          <p className="wb-module-placeholder__thanks">Thank you for your patience.</p>
        </div>
      </section>
    </div>
  );
}
