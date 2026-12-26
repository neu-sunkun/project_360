import { useCallback, useMemo, useState } from "react";
import { BrowserRouter, Routes, Route, Navigate } from "react-router-dom";
import {
  AuthenticatedTemplate,
  UnauthenticatedTemplate,
  useMsal,
} from "@azure/msal-react";
import WorkbenchLayout from "./pages/WorkbenchLayout";
import ModulePage from "./pages/ModulePage";
import Login from "./pages/Login";
import { createApiClient, clearCurrentSessionId } from "./auth/apiClient";
import { BYPASS_AUTH, mockAccount } from "./auth/bypass";
import { AUTH_PROVIDER } from "./auth/provider";
import { useKeycloakAuth } from "./auth/KeycloakContext";

export function WorkbenchRoutes({ apiClient, authAdapter }) {
  return (
    <Routes>
      <Route
        path="/"
        element={<WorkbenchLayout apiClient={apiClient} authAdapter={authAdapter} />}
      >
        {/* The authenticated home entry opens Cases; direct module URLs stay intact. */}
        <Route index element={<Navigate to="/workflow/cases" replace />} />
        {/* Every module - including federated ones like PIF - resolves
            through this one catch-all + the module registry, so adding or
            changing a module never needs a new line here. */}
        <Route path="*" element={<ModulePage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

// Each of these three branches owns exactly one provider's hooks, so none
// of them call a hook conditionally - React only ever mounts one branch
// per build (decided by AUTH_PROVIDER / BYPASS_AUTH), never switches
// between them at runtime.

function BypassApp() {
  const apiClient = useMemo(() => createApiClient(null), []);
  const authAdapter = useMemo(
    () => ({
      provider: "bypass",
      name: mockAccount().name,
      username: mockAccount().username,
      roles: mockAccount().idTokenClaims.roles,
      logout: () => window.alert("Auth bypass is on (VITE_BYPASS_AUTH=true) - there's no real session to sign out of."),
    }),
    []
  );

  return (
    <BrowserRouter>
      <WorkbenchRoutes apiClient={apiClient} authAdapter={authAdapter} />
    </BrowserRouter>
  );
}

function EntraApp({ initialAuthError }) {
  const { instance, accounts } = useMsal();
  const [reauthenticate, setReauthenticate] = useState(Boolean(initialAuthError));
  const [sessionNotice, setSessionNotice] = useState("");
  const requestSignIn = useCallback((reason) => {
    setSessionNotice(reason === "workbench-session"
      ? "Your 360 Platform session ended or could not be verified. This does not sign you out of other Microsoft applications."
      : "");
    setReauthenticate(true);
  }, []);
  const apiClient = useMemo(() => createApiClient(instance, requestSignIn), [instance, requestSignIn]);
  const account = instance.getActiveAccount() || accounts[0];
  const authAdapter = useMemo(
    () => ({
      provider: "entra",
      subject: account?.idTokenClaims?.oid || account?.homeAccountId,
      name: account?.name,
      username: account?.username,
      roles: account?.idTokenClaims?.roles || [],
      onSessionExpired: () => requestSignIn("workbench-session"),
      logout: () => {
        clearCurrentSessionId();
        return instance.logoutRedirect({ account });
      },
    }),
    [instance, account, requestSignIn]
  );

  return (
    <BrowserRouter>
      <UnauthenticatedTemplate>
        <Login initialError={initialAuthError} />
      </UnauthenticatedTemplate>

      <AuthenticatedTemplate>
        {reauthenticate
          ? <Login reauthenticate initialError={initialAuthError} notice={sessionNotice} />
          : <WorkbenchRoutes apiClient={apiClient} authAdapter={authAdapter} />}
      </AuthenticatedTemplate>
    </BrowserRouter>
  );
}

function KeycloakApp() {
  const { keycloak, initialized, authenticated } = useKeycloakAuth();
  const apiClient = useMemo(() => createApiClient(keycloak), [keycloak]);
  const authAdapter = useMemo(
    () => ({
      provider: "keycloak",
      name: keycloak.tokenParsed?.name,
      username: keycloak.tokenParsed?.preferred_username,
      roles: keycloak.tokenParsed?.roles || keycloak.tokenParsed?.realm_access?.roles || [],
      logout: () => keycloak.logout({ redirectUri: window.location.origin }),
    }),
    [keycloak, authenticated]
  );

  if (!initialized) return <div style={{ padding: 24 }}>Loading workbench…</div>;
  // onLoad: "login-required" means Keycloak already redirected away if
  // the user wasn't authenticated, so we only ever render past this point
  // once authenticated is true.
  if (!authenticated) return null;

  return (
    <BrowserRouter>
      <WorkbenchRoutes apiClient={apiClient} authAdapter={authAdapter} />
    </BrowserRouter>
  );
}

export default function App({ initialAuthError }) {
  if (BYPASS_AUTH) return <BypassApp />;
  return AUTH_PROVIDER === "keycloak" ? <KeycloakApp /> : <EntraApp initialAuthError={initialAuthError} />;
}
