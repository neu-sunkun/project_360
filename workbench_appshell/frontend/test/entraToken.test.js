import test from "node:test";
import assert from "node:assert/strict";
import { InteractionRequiredAuthError } from "@azure/msal-browser";
import { createEntraTokenProvider } from "../src/auth/entraToken.js";
import { describeEntraError } from "../src/auth/entraErrors.js";
import { expireWorkbenchSession } from "../src/auth/sessionActions.js";
import { readFileSync } from "node:fs";
import { loadWorkbenchProfile, describeWorkbenchProfileError } from "../src/auth/workbenchProfile.js";

const account = { homeAccountId: "synthetic-account" };
const request = { scopes: ["api://test/UOBKH_SG_PROJECT360_Access"] };

test("concurrent API requests share a silent token acquisition and use the active account", async () => {
  let calls = 0;
  const instance = {
    getActiveAccount: () => account,
    acquireTokenSilent: async input => {
      calls++;
      assert.deepEqual(input, { ...request, account });
      return { accessToken: "synthetic-access-token" };
    },
  };
  const acquire = createEntraTokenProvider(instance, request);
  assert.deepEqual(await Promise.all([acquire(), acquire(), acquire()]), Array(3).fill("synthetic-access-token"));
  assert.equal(calls, 1);
  assert.equal(await acquire(), "synthetic-access-token");
  assert.equal(calls, 2, "later requests let MSAL check token expiry/cache again");
});

test("interaction-required errors ask the UI to sign in once, without background popups", async () => {
  let prompts = 0;
  const error = new InteractionRequiredAuthError("interaction_required");
  const acquire = createEntraTokenProvider({
    getActiveAccount: () => account,
    acquireTokenSilent: async () => { throw error; },
  }, request, () => { prompts++; });
  const results = await Promise.allSettled([acquire(), acquire()]);
  assert.ok(results.every(result => result.status === "rejected" && result.reason === error));
  assert.equal(prompts, 1);
});

test("monitor_window_timeout errors ask the UI to sign in once and still reject", async () => {
  let prompts = 0;
  const error = Object.assign(new Error("silent renewal timed out"), { errorCode: "monitor_window_timeout" });
  const acquire = createEntraTokenProvider({
    getActiveAccount: () => account,
    acquireTokenSilent: async () => { throw error; },
  }, request, () => { prompts++; });
  const results = await Promise.allSettled([acquire(), acquire()]);
  assert.ok(results.every(result => result.status === "rejected" && result.reason === error));
  assert.equal(prompts, 1);
});

test("network/configuration errors do not trigger interactive sign-in loops", async () => {
  let prompts = 0;
  const error = new Error("synthetic connection failure");
  const acquire = createEntraTokenProvider({
    getActiveAccount: () => account,
    acquireTokenSilent: async () => { throw error; },
  }, request, () => { prompts++; });
  await assert.rejects(acquire(), error);
  assert.equal(prompts, 0);
});

test("requests cannot proceed with a missing account or empty access token", async () => {
  let calls = 0;
  const acquire = createEntraTokenProvider({
    getActiveAccount: () => null,
    acquireTokenSilent: async () => { calls++; },
  }, request);
  await assert.rejects(acquire(), error => error.code === "WORKBENCH_SIGN_IN_REQUIRED" && /Sign in/.test(error.message));
  assert.equal(calls, 0);
  const empty = createEntraTokenProvider({
    getActiveAccount: () => account, acquireTokenSilent: async () => ({ accessToken: "" }),
  }, request);
  await assert.rejects(empty(), error => error.code === "WORKBENCH_ACCESS_TOKEN_MISSING" && /API access token/.test(error.message));
});

test("changing accounts never shares another account's pending token", async () => {
  let selected = account;
  const acquire = createEntraTokenProvider({
    getActiveAccount: () => selected,
    acquireTokenSilent: async ({ account: current }) => ({ accessToken: current.homeAccountId }),
  }, request);
  const first = acquire();
  selected = { homeAccountId: "second-account" };
  const second = acquire();
  assert.deepEqual(await Promise.all([first, second]), [account.homeAccountId, "second-account"]);
});

test("sign-in error messages are actionable without exposing raw identity responses", () => {
  assert.match(describeEntraError({ errorMessage: "AADSTS50011: synthetic private details" }), /redirect URL/);
  assert.match(describeEntraError({ message: "AADSTS65001: synthetic private details" }), /consented/);
  assert.match(describeEntraError({ message: "AADSTS50105: synthetic private details" }), /assigned access/);
  assert.doesNotMatch(describeEntraError(new Error("synthetic private details")), /private details/);
});

test("Entra API rejection or idle expiry returns to workbench sign-in without Microsoft logout", () => {
  const actions = [];
  expireWorkbenchSession({
    provider: "entra",
    onSessionExpired: () => actions.push("continue-sign-in"),
    logout: () => assert.fail("Must not terminate Microsoft SSO"),
  }, () => actions.push("clear-workbench-session"), () => assert.fail("Must not call the global logout fallback"));
  assert.deepEqual(actions, ["clear-workbench-session", "continue-sign-in"]);
});

test("Entra expiry never falls back to global logout even if the UI callback is absent", () => {
  let cleared = false;
  expireWorkbenchSession({ provider: "entra" }, () => { cleared = true; }, () => assert.fail("SSO must be preserved"));
  assert.equal(cleared, true);
});

test("session expiry keeps the existing non-Entra provider behavior", () => {
  let loggedOut = false;
  expireWorkbenchSession({ provider: "keycloak" }, () => assert.fail("Entra cleanup should not run"), () => { loggedOut = true; });
  assert.equal(loggedOut, true);
});

test("session guard is wired to expiry handling, not the explicit Sign out action", () => {
  const layout = readFileSync(new URL("../src/pages/WorkbenchLayout.jsx", import.meta.url), "utf8");
  assert.match(layout, /onExpired:\s*handleSessionExpired/);
  assert.doesNotMatch(layout, /onExpired:\s*handleLogout/);
  assert.match(layout, /onLogout=\{handleLogout\}/);
  const app = readFileSync(new URL("../src/App.jsx", import.meta.url), "utf8");
  assert.match(app, /onSessionExpired:\s*\(\)\s*=>\s*requestSignIn/);
});

test("workbench profile uses authenticated backend roles and forwards cancellation", async () => {
  const signal = new AbortController().signal;
  const profile = { provider: "entra", oid: "synthetic-user", name: "Test User", username: "test@example.test", roles: ["sup"] };
  const result = await loadWorkbenchProfile({ get: async (path, config) => {
    assert.equal(path, "/me");
    assert.equal(config.signal, signal);
    return { data: profile };
  } }, signal);
  assert.deepEqual(result.roles, ["sup"]);
  assert.notEqual(result.roles, profile.roles);
  assert.equal(result.oid, profile.oid);
});

test("disabling override is reflected by empty backend roles, not a frontend sup fallback", async () => {
  const profile = await loadWorkbenchProfile({ get: async () => ({ data: { provider: "entra", oid: "synthetic-user", roles: [] } }) });
  assert.deepEqual(profile.roles, []);
});

test("invalid/failed profile retrieval never supplies default privileges", async () => {
  for (const data of [null, { provider: "entra", roles: ["sup"] },
    { provider: "keycloak", oid: "synthetic-user", roles: ["sup"] },
    { provider: "entra", oid: "synthetic-user", roles: "sup" },
    { provider: "entra", oid: "synthetic-user", roles: [null] }]) {
    await assert.rejects(loadWorkbenchProfile({ get: async () => ({ data }) }), /Invalid workbench/);
  }
  const error = new Error("synthetic API failure");
  await assert.rejects(loadWorkbenchProfile({ get: async () => { throw error; } }), error);
});

test("shell gives navbar and remote modules the backend profile and discards stale account responses", () => {
  const layout = readFileSync(new URL("../src/pages/WorkbenchLayout.jsx", import.meta.url), "utf8");
  assert.match(layout, /useWorkbenchUser\(apiClient, authAdapter\)/);
  assert.match(layout, /user=\{profile.user\}/);
  assert.match(layout, /roles:\s*profile.user.roles/);
  const hook = readFileSync(new URL("../src/hooks/useWorkbenchUser.js", import.meta.url), "utf8");
  assert.match(hook, /result\?\.accountKey === accountKey/);
  assert.match(hook, /if \(!cancelled\)/);
  assert.match(hook, /controller.abort\(\)/);
  assert.match(hook, /if \(!enabled\) return \{ user: authAdapter/);
});

test("profile failures show controlled diagnostics without exposing raw provider or API data", () => {
  const secret = "synthetic-private-token-address";
  for (const error of [new Error(secret), { errorCode: secret, response: { status: 503, data: secret } },
    { errorCode: "monitor_window_timeout", errorMessage: secret },
    { errorMessage: `AADSTS65001: ${secret}` }, { code: "WORKBENCH_PROFILE_INVALID", message: secret }]) {
    const description = describeWorkbenchProfileError(error);
    assert.equal(typeof description.message, "string");
    assert.equal(typeof description.canSignIn, "boolean");
    assert.doesNotMatch(JSON.stringify(description), new RegExp(secret));
    assert.equal(Object.hasOwn(description, "roles"), false);
  }
});

test("missing browser tokens and silent renewal timeouts offer manual sign-in recovery", () => {
  for (const error of [{ code: "WORKBENCH_SIGN_IN_REQUIRED" }, { code: "WORKBENCH_ACCESS_TOKEN_MISSING" },
    ...["no_account_error", "refresh_token_expired", "no_tokens_found", "token_refresh_required", "monitor_window_timeout", "interaction_required", "login_required", "consent_required"].map(errorCode => ({ errorCode }))]) {
    const description = describeWorkbenchProfileError(error);
    assert.equal(description.canSignIn, true);
    assert.match(description.message, /sign-in/i);
    assert.equal(description.code, error.code || error.errorCode);
  }
});

test("network, initialization and backend availability failures do not recommend repeated sign-in", () => {
  for (const error of [{ code: "ERR_NETWORK" }, { response: { status: 502 } }, { response: { status: 403 } },
    ...["no_network_connectivity", "post_request_failed", "get_request_failed", "endpoint_resolution_error", "interaction_in_progress", "uninitialized_public_client_application", "stubbed_public_client_application_called"].map(errorCode => ({ errorCode }))]) {
    assert.equal(describeWorkbenchProfileError(error).canSignIn, false);
  }
});

test("Entra configuration errors retain only a safe AADSTS code", () => {
  const description = describeWorkbenchProfileError({ errorMessage: "AADSTS65001: private-account-details" });
  assert.equal(description.code, "AADSTS65001");
  assert.match(description.message, /consented/);
  assert.equal(description.canSignIn, false);
});

test("API session rejections offer Workbench recovery rather than global Microsoft logout", () => {
  const description = describeWorkbenchProfileError({ response: { status: 401, data: "private response" } });
  assert.equal(description.code, "WORKBENCH_SESSION_REJECTED");
  assert.equal(description.canSignIn, true);
  assert.match(description.message, /will not sign you out/);
  const layout = readFileSync(new URL("../src/pages/WorkbenchLayout.jsx", import.meta.url), "utf8");
  assert.match(layout, /profile.error.canSignIn/);
  assert.match(layout, /onClick=\{handleSessionExpired\}/);
  assert.match(layout, /profile.error.message/);
  assert.match(layout, /profile.error.code/);
  const hook = readFileSync(new URL("../src/hooks/useWorkbenchUser.js", import.meta.url), "utf8");
  assert.match(hook, /describeWorkbenchProfileError\(error\)/);
});
