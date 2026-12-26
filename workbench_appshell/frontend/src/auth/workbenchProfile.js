import { describeEntraError } from "./entraErrors.js";

// UI permissions come from the same backend identity as /api/modules.
// ID-token roles cannot describe an application-local development override.
export async function loadWorkbenchProfile(apiClient, signal) {
  const { data } = await apiClient.get("/me", { signal });
  if (data?.provider !== "entra" || typeof data.oid !== "string" || !data.oid ||
      !Array.isArray(data.roles) || data.roles.some(role => typeof role !== "string")) {
    throw Object.assign(new Error("Invalid workbench user profile"), { code: "WORKBENCH_PROFILE_INVALID" });
  }
  return { oid: data.oid, name: data.name, username: data.username, roles: [...data.roles] };
}
// Only controlled text/codes reach the UI. Never render raw Axios/MSAL responses,
// claims, request URLs, headers or credentials, including on unknown failures.
export function describeWorkbenchProfileError(error) {
  const status = error?.response?.status;
  if (status === 401) return {
    code: "WORKBENCH_SESSION_REJECTED",
    message: "Your Workbench session could not be verified. Continue sign-in to obtain a fresh API token. This will not sign you out of other Microsoft applications.",
    canSignIn: true,
  };
  if (status === 403) return {
    code: "WORKBENCH_ACCESS_DENIED",
    message: "The Workbench API refused this request. Ask your administrator to check your application access.",
    canSignIn: false,
  };
  if (typeof status === "number") return {
    code: "WORKBENCH_API_REQUEST_FAILED",
    message: "The Workbench API could not load your profile. Retry, or ask your administrator to check backend availability.",
    canSignIn: false,
  };
  if (error?.code === "WORKBENCH_PROFILE_INVALID") return {
    code: error.code,
    message: "Workbench received an unexpected user profile. Ask your administrator to check the frontend/backend API contract.",
    canSignIn: false,
  };
  if (error?.code === "WORKBENCH_SIGN_IN_REQUIRED" || error?.code === "WORKBENCH_ACCESS_TOKEN_MISSING") return {
    code: error.code,
    message: "The browser does not have a usable Workbench sign-in token. Continue sign-in to verify your account; other Microsoft sessions are preserved.",
    canSignIn: true,
  };
  if (["ERR_NETWORK", "ECONNABORTED", "ETIMEDOUT"].includes(error?.code)) return {
    code: "WORKBENCH_NETWORK_ERROR",
    message: "The browser could not reach Workbench. Check your connection and retry.",
    canSignIn: false,
  };
  const aadsts = String(error?.errorMessage || error?.message || "").match(/AADSTS\d+/)?.[0];
  if (aadsts) return { code: aadsts, message: describeEntraError(error), canSignIn: false };
  const codes = {
    no_account_error: "No active Microsoft account is selected. Continue sign-in to verify your account.",
    no_tokens_found: "Microsoft sign-in needs to be renewed. Continue sign-in to obtain a Workbench API token.",
    refresh_token_expired: "Microsoft sign-in needs to be renewed. Continue sign-in to obtain a Workbench API token.",
    token_refresh_required: "Microsoft sign-in needs to be renewed. Continue sign-in to obtain a Workbench API token.",
    interaction_required: "Microsoft requires an interactive sign-in before Workbench can continue.",
    login_required: "Microsoft requires an interactive sign-in before Workbench can continue.",
    consent_required: "Microsoft requires consent for Workbench. Continue sign-in, or contact your administrator if approval is required.",
    monitor_window_timeout: "Silent Microsoft sign-in timed out. Continue sign-in to verify your account in the main browser window.",
    no_network_connectivity: "The browser could not reach Microsoft Entra. Check your connection and retry.",
    post_request_failed: "The browser could not complete its Microsoft Entra token request. Check your connection and retry.",
    get_request_failed: "The browser could not complete its Microsoft Entra discovery request. Check your connection and retry.",
    endpoint_resolution_error: "Microsoft Entra configuration could not be loaded. Check your connection and ask your administrator to verify the tenant configuration.",
    uninitialized_public_client_application: "Microsoft sign-in is not ready. Reload Workbench and try again.",
    stubbed_public_client_application_called: "Microsoft sign-in was not connected to the application. Ask your administrator to check the frontend authentication provider.",
    interaction_in_progress: "A Microsoft sign-in is already in progress. Finish that sign-in, then retry.",
  };
  if (Object.hasOwn(codes, error?.errorCode)) return {
    code: error.errorCode,
    message: codes[error.errorCode],
    canSignIn: ["no_account_error", "no_tokens_found", "refresh_token_expired", "token_refresh_required", "interaction_required", "login_required", "consent_required", "monitor_window_timeout"].includes(error.errorCode),
  };
  return {
    code: "WORKBENCH_PROFILE_LOAD_FAILED",
    message: "Your Workbench profile could not be loaded. Retry, or continue sign-in to obtain a fresh Workbench API token. This will not sign you out of other Microsoft applications.",
    canSignIn: true,
  };
}
