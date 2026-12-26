import axios from "axios";
import { apiRequest } from "./msalConfig";
import { BYPASS_AUTH } from "./bypass";
import { AUTH_PROVIDER } from "./provider";
import { createEntraTokenProvider } from "./entraToken";

// Module-level, not component state: one browser tab has one session, and
// every apiClient instance (recreated on token/instance changes) should
// share it so the backend keeps recognizing this as the same login
// instead of minting a fresh session record on every re-render.
let sessionId = null;
let csrfToken = null;

/**
 * Creates an axios instance bound to the active auth provider (MSAL or
 * Keycloak - authHandle is that provider's instance/keycloak object) so
 * every request carries a fresh bearer token, and echoes back the
 * server-issued x-session-id header so the backend's session store
 * (idle/absolute timeout, concurrent-session limits - see
 * backend/src/auth/sessionStore.js) ties repeat calls to one session
 * instead of creating a new one per request.
 *
 * In bypass mode (VITE_BYPASS_AUTH=true) no token is acquired at all -
 * the backend must have its own BYPASS_AUTH=true to accept the
 * unauthenticated request (see backend/.env.example).
 */
export function createApiClient(authHandle, onInteractionRequired) {
  const backend = authHandle?.mode === "backend";
  const client = axios.create({ baseURL: "/api", withCredentials: backend });
  const acquireAccessToken = !backend && !BYPASS_AUTH && AUTH_PROVIDER === "entra"
    ? createEntraTokenProvider(authHandle, apiRequest, onInteractionRequired)
    : null;

  client.interceptors.request.use(async (config) => {
    if (sessionId) config.headers["x-session-id"] = sessionId;
    if (backend) {
      if (csrfToken && !["get", "head", "options"].includes((config.method || "get").toLowerCase())) config.headers["X-CSRF-Token"] = csrfToken;
      for (const name of Object.keys(config.headers)) if (name.toLowerCase() === "authorization") delete config.headers[name];
      return config;
    }
    if (BYPASS_AUTH) return config;

    if (AUTH_PROVIDER === "keycloak") {
      const keycloak = authHandle;
      try {
        await keycloak.updateToken(30);
      } catch {
        keycloak.login();
        return config;
      }
      config.headers.Authorization = `Bearer ${keycloak.token}`;
      return config;
    }

    // Entra ID / MSAL
    config.headers.Authorization = `Bearer ${await acquireAccessToken()}`;

    return config;
  });

  const captureSessionId = (response) => {
    const sid = response?.headers?.["x-session-id"];
    if (sid) sessionId = sid;
    const csrf = response?.headers?.["x-csrf-token"];
    if (csrf) csrfToken = csrf;
  };

  client.interceptors.response.use(
    (response) => {
      captureSessionId(response);
      return response;
    },
    (error) => {
      captureSessionId(error.response);
      return Promise.reject(error);
    }
  );

  return client;
}

export function getCurrentSessionId() {
  return sessionId;
}

export function clearCurrentSessionId() {
  sessionId = null;
  csrfToken = null;
}
