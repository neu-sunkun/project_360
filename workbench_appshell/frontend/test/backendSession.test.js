import test from "node:test";
import assert from "node:assert/strict";
import { backendCallback, backendLoginUrl, authenticationMode } from "../src/auth/backendSession.js";

test("existing root redirect forwards only the sign-in response to backend", () => {
  assert.equal(backendCallback({ search: "?code=synthetic&state=bound&extra=discard" }), "/api/auth/entra/callback/workbench?code=synthetic&state=bound");
  assert.equal(backendCallback({ search: "?code=synthetic" }), null);
  assert.equal(backendCallback({ search: "?state=bound&error=access_denied" }), "/api/auth/entra/callback/workbench?state=bound&error=access_denied");
});
test("login preserves the application's original deep link", () => {
  assert.equal(backendLoginUrl({ pathname: "/workflow/cases", search: "?status=OPEN&auth_error=discard", hash: "#case" }), "/api/auth/entra/login?returnTo=%2Fworkflow%2Fcases%3Fstatus%3DOPEN%23case");
});
test("authentication mode is server controlled and failures never silently downgrade", async () => {
  let options;
  assert.deepEqual(await authenticationMode(async (_, value) => { options = value; return { ok: true, json: async () => ({ mode: "backend" }) }; }), { mode: "backend" });
  assert.equal(options.credentials, "same-origin");
  await assert.rejects(authenticationMode(async () => ({ ok: false })), /unavailable/);
  await assert.rejects(authenticationMode(async () => ({ ok: true, json: async () => ({ mode: "unknown" }) })), /invalid/);
});
