// A workbench API rejection/idle timeout is not a request to end Microsoft SSO.
// Only the user's explicit Sign out action may invoke Entra logoutRedirect.
export function expireWorkbenchSession(authAdapter, clearSession, fallbackLogout) {
  if (authAdapter.provider === "entra") {
    clearSession();
    return authAdapter.onSessionExpired?.();
  }
  return fallbackLogout();
}
