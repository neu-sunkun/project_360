import React, { useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import CdbWorkspace from "./CdbWorkspace";
import MfeBoundary from "./MfeBoundary";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts";
import { loadCdbWorkspace } from "./utils/cdbService";

function CdbApp({ apiClient, pathname, navigate }) {
  const [workspace, setWorkspace] = useState({ status: "loading", operational: false });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setWorkspace({ status: "loading", operational: false });
    loadCdbWorkspace(apiClient, controller.signal).then(data => {
      if (!controller.signal.aborted) setWorkspace({ status: "ready", operational: data.operationalFeatures });
    }).catch(() => {
      if (!controller.signal.aborted) setWorkspace({ status: "failed", operational: false });
    });
    return () => controller.abort();
  }, [apiClient, revision]);
  return <CdbWorkspace
    apiClient={apiClient}
    pathname={pathname}
    operational={workspace.operational}
    status={workspace.status}
    onRetry={() => setRevision(value => value + 1)}
    onBack={() => navigate("/clients/inhouse-systems")}
    onViewGoldClient={clientId => navigate(`/clients/360/client/${clientId}`)}
  />;
}

export const contractVersion = version;
const lifecycle = createMfeLifecycle({ createRoot, definition, render: props => <div className="mfe-cdb" data-mfe="cdb" style={{ minWidth: 0 }}><MfeBoundary><CdbApp {...props} /></MfeBoundary></div> });
export function mount(container, props = {}) { lifecycle.mount(container, props); }
export function unmount(container) { lifecycle.unmount(container); }
