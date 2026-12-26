import React from "react";
import ReactDOM from "react-dom/client";
import { PublicClientApplication, EventType } from "@azure/msal-browser";
import { MsalProvider } from "@azure/msal-react";
import { msalConfig } from "./auth/msalConfig";
import { KeycloakProvider } from "./auth/KeycloakContext";
import { AUTH_PROVIDER } from "./auth/provider";
import { BYPASS_AUTH } from "./auth/bypass";
import App from "./App";
import "./index.css";
import { clearCurrentSessionId } from "./auth/apiClient";
import { describeEntraError } from "./auth/entraErrors";
import { authenticationMode, backendCallback } from "./auth/backendSession";
import BackendEntraApp from "./auth/BackendEntraApp";

function renderApp(children) {
  ReactDOM.createRoot(document.getElementById("root")).render(
    <React.StrictMode>{children}</React.StrictMode>
  );
}

if (BYPASS_AUTH) {
  // Local dev only: skips both Entra ID and Keycloak entirely. See auth/bypass.js.
  renderApp(<App />);
} else if (AUTH_PROVIDER === "keycloak") {
  renderApp(
    <KeycloakProvider>
      <App />
    </KeycloakProvider>
  );
} else {
  async function startEntra() {
    const configuration = await authenticationMode();
    const callback = backendCallback(window.location, configuration.application || "workbench");
    const serviceState = new URLSearchParams(window.location.search).get("state")?.startsWith("entra-service.");
    if (callback && (configuration.mode === "backend" || serviceState)) { window.location.replace(callback); return; }
    if (configuration.mode === "backend") {
      renderApp(<BackendEntraApp />);
      return;
    }
    const msalInstance = new PublicClientApplication(msalConfig);
    await msalInstance.initialize();
    msalInstance.addEventCallback((event) => {
      if (
        event.eventType === EventType.LOGIN_SUCCESS ||
        event.eventType === EventType.ACQUIRE_TOKEN_SUCCESS
      ) {
        const account = event.payload.account;
        if (account) msalInstance.setActiveAccount(account);
        if (event.eventType === EventType.LOGIN_SUCCESS) clearCurrentSessionId();
      }
    });

    let initialAuthError;
    try {
      const result = await msalInstance.handleRedirectPromise();
      if (result?.account) msalInstance.setActiveAccount(result.account);
    } catch (error) {
      initialAuthError = error;
    }
    if (!msalInstance.getActiveAccount()) {
      const accounts = msalInstance.getAllAccounts();
      if (accounts.length > 0) msalInstance.setActiveAccount(accounts[0]);
    }
    renderApp(
      <MsalProvider instance={msalInstance}>
        <App initialAuthError={initialAuthError} />
      </MsalProvider>
    );
  }

  startEntra().catch(error => {
    renderApp(<div role="alert" style={{ padding: 24 }}>
      <h1>Unable to initialise sign-in</h1>
      <p>{describeEntraError(error)}</p>
      <button onClick={() => window.location.reload()}>Try again</button>
    </div>);
  });
}
