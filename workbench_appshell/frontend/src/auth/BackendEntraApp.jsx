import { useCallback, useEffect, useMemo, useState } from "react";
import { BrowserRouter } from "react-router-dom";
import { WorkbenchRoutes } from "../App";
import { createApiClient, clearCurrentSessionId } from "./apiClient";
import { backendLoginUrl } from "./backendSession";
import "../pages/Login.css";

export default function BackendEntraApp() {
  const [state, setState] = useState({ loading: true });
  const [attempt, setAttempt] = useState(0);
  const apiClient = useMemo(() => createApiClient({ mode: "backend" }), []);
  const expired = useCallback(() => setState({ login: true, notice: "Your Workbench session ended. Continue sign-in to verify your account." }), []);
  useEffect(() => {
    const abort = new AbortController();
    apiClient.get("/me", { signal: abort.signal }).then(({ data }) => {
      if (!abort.signal.aborted) setState({ user: data });
    }).catch(error => {
      if (abort.signal.aborted) return;
      setState(error.response?.status === 401 ? { login: true } : { canSignIn: error.response?.status !== 403, error: error.response?.status === 403
        ? "Your account does not currently have Workbench access. Contact your administrator."
        : "Workbench sign-in is temporarily unavailable. Retry, or contact your administrator." });
    });
    return () => abort.abort();
  }, [apiClient, attempt]);
  const adapter = useMemo(() => ({ provider: "entra", subject: state.user?.oid,
    onSessionExpired: expired, logout: result => {
      clearCurrentSessionId();
      const target = result?.endSessionEndpoint;
      window.location.assign(typeof target === "string" && target.startsWith("https://login.microsoftonline.com/") ? target : "/");
    } }), [state.user?.oid, expired]);
  const signIn=()=>{clearCurrentSessionId();window.location.assign(backendLoginUrl(window.location));};
  if (state.loading) return <div style={{ padding: 24 }}>Loading Workbench…</div>;
  if (state.login || state.error) return <div style={{ minHeight: "100vh", display: "grid", placeItems: "center", background: "var(--wb-navy)", color: "white" }}>
    <section style={{ maxWidth: 560, padding: 28, textAlign: "center" }}>
      <h1>360 Platform</h1>
      <p role={state.error ? "alert" : undefined}>{state.error || state.notice || (new URLSearchParams(window.location.search).has("auth_error")
        ? "Microsoft sign-in could not be completed. Retry sign-in, or contact your administrator."
        : "Sign in with your organisation account to continue.")}</p>
      {state.error ? <><button type="button" className="wb-login-button" onClick={() => { setState({ loading: true }); setAttempt(value => value + 1); }}>Retry</button>{state.canSignIn&&<button type="button" className="wb-login-button" style={{marginLeft:12}} onClick={signIn}>Sign in again</button>}</>
        : <button type="button" className="wb-login-button" onClick={signIn}>Sign in with Microsoft Entra ID</button>}
    </section>
  </div>;
  return <BrowserRouter><WorkbenchRoutes apiClient={apiClient} authAdapter={adapter} /></BrowserRouter>;
}
