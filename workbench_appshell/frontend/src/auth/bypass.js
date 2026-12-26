/**
 * Local-dev auth bypass. When VITE_BYPASS_AUTH=true, the app skips the
 * Entra ID / MSAL login flow entirely and renders the workbench with a
 * mock signed-in user. Pairs with BYPASS_AUTH=true on the backend
 * (backend/.env) - set both, or neither; a mismatch just means API calls
 * will 401.
 *
 * NEVER ship a build with VITE_BYPASS_AUTH=true - this flag is baked into
 * the client bundle at build time and is not a runtime secret.
 */
export const BYPASS_AUTH = import.meta.env.VITE_BYPASS_AUTH === "true";

export function mockAccount() {
  const roles = (import.meta.env.VITE_BYPASS_USER_ROLES || "sup")
    .split(",")
    .map((r) => r.trim())
    .filter(Boolean);

  return {
    name: import.meta.env.VITE_BYPASS_USER_NAME || "Local Dev User",
    username: import.meta.env.VITE_BYPASS_USER_UPN || "dev@localhost",
    idTokenClaims: { roles },
  };
}
