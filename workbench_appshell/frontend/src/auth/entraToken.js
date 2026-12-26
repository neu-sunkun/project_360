import { InteractionRequiredAuthError } from "@azure/msal-browser";

// Share silent acquisition across simultaneous API calls. Interactive sign-in
// belongs to the Login component, not background polling or Axios interceptors.
export function createEntraTokenProvider(instance, request, onInteractionRequired) {
  let pending = null;
  let pendingAccountId = null;

  return function acquireAccessToken() {
    const account = instance.getActiveAccount();
    if (!account) {
      const error = Object.assign(new Error("Sign in before calling the workbench API"), {
        code: "WORKBENCH_SIGN_IN_REQUIRED",
      });
      return Promise.reject(error);
    }
    if (pending && pendingAccountId === account.homeAccountId) return pending;

    pendingAccountId = account.homeAccountId;
    const operation = Promise.resolve()
      .then(() => instance.acquireTokenSilent({ ...request, account }))
      .then(result => {
        if (!result.accessToken) throw Object.assign(new Error("Entra did not return an API access token"), {
          code: "WORKBENCH_ACCESS_TOKEN_MISSING",
        });
        return result.accessToken;
      })
      .catch(error => {
        // X-Frame-Options: DENY blocks MSAL's hidden silent-renewal iframe, surfacing as monitor_window_timeout.
        if (error instanceof InteractionRequiredAuthError || error?.errorCode === "monitor_window_timeout") {
          onInteractionRequired?.();
        }
        throw error;
      })
      .finally(() => {
        if (pending === operation) {
          pending = null;
          pendingAccountId = null;
        }
      });
    pending = operation;
    return operation;
  };
}
