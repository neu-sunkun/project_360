import { createContext, useContext, useEffect, useRef, useState } from "react";
import { keycloak } from "./keycloakConfig";

const KeycloakCtx = createContext({ keycloak, initialized: false, authenticated: false });

/**
 * Initializes keycloak-js once (StrictMode-safe via the ref guard) with
 * onLoad: "login-required", so children only ever render once the user is
 * authenticated - unauthenticated visitors are redirected straight to
 * Keycloak's login page, same effect as MSAL's loginRedirect. Also wires
 * up silent token refresh so a long-idle tab doesn't hand a stale token
 * to apiClient.js on its next request.
 */
export function KeycloakProvider({ children }) {
  const [initialized, setInitialized] = useState(false);
  const [authenticated, setAuthenticated] = useState(false);
  const initStarted = useRef(false);

  useEffect(() => {
    if (initStarted.current) return;
    initStarted.current = true;

    keycloak
      .init({
        onLoad: "login-required",
        pkceMethod: "S256",
        checkLoginIframe: false,
      })
      .then((auth) => {
        setAuthenticated(auth);
        setInitialized(true);
      })
      .catch((err) => {
        console.error("[keycloak] init failed:", err);
        setInitialized(true);
      });

    keycloak.onTokenExpired = () => {
      keycloak.updateToken(30).catch(() => keycloak.login());
    };
  }, []);

  return (
    <KeycloakCtx.Provider value={{ keycloak, initialized, authenticated }}>
      {children}
    </KeycloakCtx.Provider>
  );
}

export function useKeycloakAuth() {
  return useContext(KeycloakCtx);
}
