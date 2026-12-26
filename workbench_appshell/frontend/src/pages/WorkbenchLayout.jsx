import { useCallback } from "react";
import { Outlet, useLocation } from "react-router-dom";
import NavBar from "../components/NavBar/NavBar";
import SideBar from "../components/SideBar/SideBar";
import { useModules } from "../modules/useModules";
import { useSessionGuard } from "../hooks/useSessionGuard";
import { useWorkbenchUser } from "../hooks/useWorkbenchUser";
import { BYPASS_AUTH } from "../auth/bypass";
import { clearCurrentSessionId } from "../auth/apiClient";
import { expireWorkbenchSession } from "../auth/sessionActions";

import "./FlowableWorkspace.css";

export default function WorkbenchLayout({ apiClient, authAdapter }) {
  const { modules, loading, error, refresh } = useModules(apiClient);
  const profile = useWorkbenchUser(apiClient, authAdapter);
  const { pathname } = useLocation();
  const isFlowablePage = pathname === "/workflow" || pathname.startsWith("/workflow/");
  const isDelegationPage = pathname === "/my/availability" || pathname.startsWith("/my/availability/");

  const handleLogout = useCallback(async () => {
    let logoutResult;
    if (!BYPASS_AUTH) {
      // Best-effort: revoke the server-side session record even if this
      // call fails (e.g. it's already expired) - the provider redirect
      // below still signs the browser out either way.
      try {
        logoutResult = (await apiClient.post("/auth/logout")).data;
      } catch {
        /* ignore */
      }
    }
    authAdapter.logout(logoutResult);
  }, [apiClient, authAdapter]);

  const handleSessionExpired = useCallback(() => {
    return expireWorkbenchSession(authAdapter, clearCurrentSessionId, handleLogout);
  }, [authAdapter, handleLogout]);

  const { warning, dismissWarning } = useSessionGuard(apiClient, {
    onExpired: handleSessionExpired,
  });

  if (loading || profile.loading) return <div style={{ padding: 24 }}>Loading workbench…</div>;
  if (profile.error) return (
    <div style={{ minHeight: "100vh", display: "grid", placeItems: "center", padding: 24, boxSizing: "border-box", background: "var(--wb-navy)", color: "#fff" }}>
      <section role="alert" style={{ maxWidth: 560, padding: 28, borderRadius: 12, background: "#fff", color: "var(--wb-navy)", boxShadow: "0 12px 36px rgba(0,0,0,0.15)" }}>
        <h1 style={{ margin: "0 0 16px", fontSize: 24 }}>Unable to load Workbench</h1>
        <p style={{ margin: "0 0 16px", lineHeight: 1.6 }}>{profile.error.message}</p>
        <p style={{ margin: "0 0 20px", fontSize: 12, color: "#52657a" }}>Diagnostic: {profile.error.code}</p>
        <div style={{ display: "flex", flexWrap: "wrap", gap: 10 }}>
          <button onClick={profile.retry} style={{ padding: "9px 16px", borderRadius: 6, border: "1px solid #cbd5e1", background: "#fff", color: "var(--wb-navy)", cursor: "pointer" }}>Retry</button>
          {profile.error.canSignIn && <button onClick={handleSessionExpired} style={{ padding: "9px 16px", borderRadius: 6, border: "none", background: "var(--wb-navy)", color: "#fff", cursor: "pointer" }}>Continue sign-in</button>}
        </div>
      </section>
    </div>
  );
  if (error)
    return (
      <div style={{ padding: 24, color: "crimson" }}>
        Failed to load module registry: {error.message}
        <button type="button" onClick={refresh}>Retry</button>
      </div>
    );

  return (
    <div className={isFlowablePage ? "wb-workflow-workspace" : undefined} style={{ display: "flex", height: isFlowablePage ? "100dvh" : "100vh", minHeight: isFlowablePage ? 0 : 700, overflow: "hidden" }}>
      <SideBar modules={modules} />
      <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column" }}>
        <NavBar
          apiClient={apiClient}
          modules={modules}
          user={profile.user}
          onLogout={handleLogout}
          onSessionExpired={handleSessionExpired}
          orgName="Workbench"
        />
        {warning && (
          <div
            style={{
              background: "#B45309",
              color: "#fff",
              padding: "8px 16px",
              fontSize: 13,
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 12,
            }}
          >
            <span>You've been idle for a while — your workbench session will end soon.</span>
            <button
              onClick={dismissWarning}
              style={{
                background: "rgba(255,255,255,0.2)",
                border: "none",
                color: "#fff",
                padding: "4px 12px",
                borderRadius: 4,
                cursor: "pointer",
                fontSize: 13,
              }}
            >
              Stay signed in
            </button>
          </div>
        )}
        <main style={{ flex: 1, minHeight: 0, overflowY: isFlowablePage ? "hidden" : "auto", background: "#fff", display: isFlowablePage ? "flex" : undefined }}>
          <div style={isFlowablePage ? { width:"100%", minWidth:0, minHeight:0, display:"flex", flexDirection:"column" } : isDelegationPage ? { width:"100%", minWidth:0, boxSizing:"border-box", padding:"20px 24px 56px" } : { maxWidth:1440, margin:"0 auto", padding:"20px 24px 56px" }}>
            {/* `modules` is passed through so ModulePage can resolve the
                current path against the same registry NavBar/SideBar use,
                without a second GET /api/modules call. */}
            <Outlet context={{ apiClient, roles: profile.user.roles || [], modules }} />
          </div>
        </main>
      </div>
    </div>
  );
}
