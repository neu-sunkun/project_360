# UAM Customer Portal MFE Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Open the UAM Customer Portal (`<uam-customer-portal>`, built in the UAM repository) as a federated module inside the workbench shell, signed in through the workbench's own login.

**Architecture:** A thin contract-v1 package `mfe-uam/` wraps a copied, prebuilt `vendor/uam.js` and mounts `<uam-customer-portal auth-mode="embedded">`. The workbench backend becomes a UAM "host": it signs one-time ES256 host JWTs for signed-in users (`POST /api/uam/host-token`) and publishes the public key (`GET /api/uam/jwks.json`). The UAM backend keeps running from its own repository; it trusts the workbench through a host-registry file shipped in `deploy/uam/`.

**Tech Stack:** Express 4 (CommonJS) + `node:crypto` + `node:test` in `backend/`; Vite 8 library build, plain ES modules and `node:test` in `mfe-uam/`. No new runtime dependencies.

---

## Decisions taken (defaults — change them here first if they are wrong)

| Item | Value | Why |
|---|---|---|
| Source of the portal UI | Copy `UAM Customer Micro Frontend/dist/uam.js` into `mfe-uam/vendor/uam.js` (option A, chosen by Mingzhi 2026-10-08) | UAM repo stays the single source; no fork |
| Vendored build | UAM `main` `ac2e496`, front-end source clean, `dist/uam.js` built 2026-10-08 22:42 | Recorded in `vendor/uam.source.json` |
| Module key / route / label | `uam` / `/clients/uam` / `UAM Customer Portal`, abbr `UA`, group `Clients`, order 13 | Fits the Clients group beside Master Search |
| Roles | `["*"]` | Same as the other Clients modules; the host-token route enforces the same registry roles server-side |
| Remote port | `5179` (Compose `5179:80`) | README's free example port |
| Host issuer | `workbench-local` (`UAM_HOST_ISSUER`) | Must equal `issuer` in the UAM host registry |
| Host token `sub` | `<provider>:<oid>` of the signed-in user | Same ownership key the workbench uses for its own stores |
| Host token scopes | `bulk.submit`, `bulk.read` (`UAM_HOST_TOKEN_SCOPES`) | The running UAM server still authorizes by host scope (legacy `main.ts`) |
| Host token lifetime | 60 s, single use (`jti`) | Same as UAM's own mock host |
| Signing key | `UAM_HOST_SIGNING_JWK` (private EC P-256 JWK). Unset in development: a per-process key. Unset in production: the route answers 503 | No secret is committed; a dev restart publishes a new `kid` |
| UAM API base | `UAM_API_BASE_URL`, default `http://127.0.0.1:3000/uam/v1` | Returned with each host token; the browser calls UAM directly |
| UAM host registry for this host | `deploy/uam/hosts.workbench-local.json` in this repository | UAM: "Each deployed environment supplies its own file" |

Facts measured before writing this plan (2026-10-08):

- The UAM verifier (`UAM Customer Backend/src/adapters/outbound/security/jose-host-token-verifier.ts`) requires a registered `iss`, an asymmetric `alg`, `aud === "uam"`, numeric future `exp`, non-blank `sub` and `jti`, and `scope` as a **non-empty array** of unique strings. The session exchange also compares the browser `Origin` with the registry entry.
- Importing `vendor/uam.js` in plain Node fails with `ReferenceError: HTMLElement is not defined`; with `globalThis.HTMLElement` and `globalThis.customElements` stubs it imports and exports `DEFAULT_API_BASE, PORTAL_TAG, TAG, UamBulkUpdateElement, UamCustomerPortalElement, emit`.
- `uam.js` contains no `import.meta`, no dynamic `import()` and no `process.env`, so the shell's Blob-URL import works.
- One line of `uam.js` matches the copied contract test's import-boundary regex, so the file must live outside `src/`.
- `<uam-customer-portal>` asks for its first host token inside `connectedCallback` (`sessionCoordinator.requestInitial()`), and reads `api-base` only on connect. The listener and `api-base` must therefore be set **before** the element is appended.
- `.gitignore` ignores `backend/test/*` and `/mfe-*/scripts/*` except listed files; new files there need explicit exceptions.

## File structure

| File | Responsibility |
|---|---|
| Create `backend/src/uam/hostToken.js` | Load/generate the ES256 key, publish JWKS, mint host tokens |
| Create `backend/src/routes/uam.routes.js` | `GET /api/uam/jwks.json` (public), `POST /api/uam/host-token` (authenticated, role-checked) |
| Modify `backend/src/app.js` | Mount `/api/uam` |
| Create `backend/test/uamHostToken.test.js` | Unit tests for the issuer |
| Create `backend/test/uamRoutes.integration.test.js` | Real Express/gateway tests for both routes |
| Modify `backend/test/mfeNaming.test.js` | Add `mfe-uam` |
| Modify `backend/.env.example` | Document the four `UAM_*` variables |
| Modify `backend/src/config/modules.json` | Register the `uam` module |
| Create `deploy/uam/hosts.workbench-local.json` | UAM host registry entry for the local workbench |
| Create `mfe-uam/` (package) | Contract-v1 wrapper: `package.json`, lockfile, `mfe.config.json`, `vite.config.js`, `src/entry.js`, `src/portalRoot.js`, `src/contracts.js`, `scripts/*`, `test/*`, `vendor/*`, Docker/nginx files |
| Modify `docker-compose.yml` | `mfe-uam` service |
| Modify `scripts/verify-remotes.mjs`, `scripts/test-all.ps1` | Include `mfe-uam` |
| Modify `.gitignore` | Keep the new tests and `sync-uam.mjs` versioned |
| Modify `README.md`, `AGENTS.md` | Document the module, ports, variables and update flow |

All paths are relative to the `workbench_appshell/` root. Work on branch `feature/uam-mfe`. Never push.

---

### Task 1: Host token issuer (backend)

**Files:**
- Create: `backend/src/uam/hostToken.js`
- Test: `backend/test/uamHostToken.test.js`
- Modify: `.gitignore` (exception for the new tests)

- [ ] **Step 1: Keep the new backend tests versioned**

In `.gitignore`, after the line `!backend/test/masterSearchExport.test.js`, add:

```gitignore
!backend/test/uamHostToken.test.js
!backend/test/uamRoutes.integration.test.js
```

- [ ] **Step 2: Write the failing test**

Create `backend/test/uamHostToken.test.js`:

```js
// The tokens must satisfy UAM's verifier: UAM Customer Backend/src/adapters/outbound/
// security/jose-host-token-verifier.ts (registered iss, aud "uam", future exp,
// non-blank sub and jti, scope as a non-empty array of unique strings).
const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const { createUamHostTokenIssuer } = require("../src/uam/hostToken");

function decode(token) {
  const [header, payload, signature] = token.split(".");
  return {
    header: JSON.parse(Buffer.from(header, "base64url")),
    payload: JSON.parse(Buffer.from(payload, "base64url")),
    input: `${header}.${payload}`,
    signature: Buffer.from(signature, "base64url"),
  };
}

function verifiesAgainst(jwks, token) {
  const { header, input, signature } = decode(token);
  const jwk = jwks.keys.find(key => key.kid === header.kid);
  if (!jwk) return false;
  const key = crypto.createPublicKey({ key: jwk, format: "jwk" });
  return crypto.verify("sha256", Buffer.from(input), { key, dsaEncoding: "ieee-p1363" }, signature);
}

test("development issuer signs a 60-second ES256 host token UAM accepts", () => {
  const issuer = createUamHostTokenIssuer({ NODE_ENV: "development" }, { now: () => 1_700_000_000_000 });
  const { token, expiresIn } = issuer.mint("bypass:user-1");
  const { header, payload } = decode(token);
  assert.equal(header.alg, "ES256");
  assert.equal(header.typ, "JWT");
  assert.equal(payload.iss, "workbench-local");
  assert.equal(payload.aud, "uam");
  assert.equal(payload.sub, "bypass:user-1");
  assert.deepEqual(payload.scope, ["bulk.submit", "bulk.read"]);
  assert.equal(payload.iat, 1_700_000_000);
  assert.equal(payload.exp, 1_700_000_060);
  assert.equal(expiresIn, 60);
  assert.ok(verifiesAgainst(issuer.jwks(), token));
  assert.equal(issuer.configured, true);
  assert.equal(issuer.apiBase, "http://127.0.0.1:3000/uam/v1");
});

test("every host token carries a fresh jti", () => {
  const issuer = createUamHostTokenIssuer({ NODE_ENV: "development" });
  const first = decode(issuer.mint("bypass:user-1").token).payload.jti;
  const second = decode(issuer.mint("bypass:user-1").token).payload.jti;
  assert.match(first, /^[0-9a-f-]{36}$/);
  assert.notEqual(first, second);
});

test("JWKS publishes one public ES256 key and never the private part", () => {
  const { keys } = createUamHostTokenIssuer({ NODE_ENV: "development" }).jwks();
  assert.equal(keys.length, 1);
  assert.equal(keys[0].kty, "EC");
  assert.equal(keys[0].crv, "P-256");
  assert.equal(keys[0].alg, "ES256");
  assert.equal(keys[0].use, "sig");
  assert.ok(keys[0].kid);
  assert.equal(keys[0].d, undefined);
});

test("configured issuer, scopes, API base and signing key are used", () => {
  const { privateKey, publicKey } = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
  const issuer = createUamHostTokenIssuer({
    NODE_ENV: "production",
    UAM_HOST_SIGNING_JWK: JSON.stringify(privateKey.export({ format: "jwk" })),
    UAM_HOST_ISSUER: "workbench-sit",
    UAM_HOST_TOKEN_SCOPES: " bulk.read, bulk.read ,bulk.submit,",
    UAM_API_BASE_URL: "https://uam.example.test/uam/v1",
  });
  const { token } = issuer.mint("entra:oid-1");
  const { payload, input, signature } = decode(token);
  assert.equal(payload.iss, "workbench-sit");
  assert.deepEqual(payload.scope, ["bulk.read", "bulk.submit"]);
  assert.equal(issuer.apiBase, "https://uam.example.test/uam/v1");
  assert.ok(crypto.verify("sha256", Buffer.from(input), { key: publicKey, dsaEncoding: "ieee-p1363" }, signature));
  assert.ok(verifiesAgainst(issuer.jwks(), token));
});

test("production refuses to sign without a configured key", () => {
  const issuer = createUamHostTokenIssuer({ NODE_ENV: "production" });
  assert.equal(issuer.configured, false);
  assert.deepEqual(issuer.jwks(), { keys: [] });
  assert.throws(() => issuer.mint("entra:oid-1"), /not configured/);
});

test("a public-only key is rejected at startup", () => {
  const { publicKey } = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
  assert.throws(
    () => createUamHostTokenIssuer({ UAM_HOST_SIGNING_JWK: JSON.stringify(publicKey.export({ format: "jwk" })) }),
    /private EC P-256 JWK/,
  );
});
```

- [ ] **Step 3: Run the test to verify it fails**

Run (from `backend/`, after `npm ci`): `node --test test/uamHostToken.test.js`
Expected: FAIL — `Cannot find module '../src/uam/hostToken'`.

- [ ] **Step 4: Implement the issuer**

Create `backend/src/uam/hostToken.js`:

```js
/**
 * Signs the one-time host JWT that <uam-customer-portal> exchanges at the UAM
 * backend's POST /uam/v1/session. In UAM's terms the workbench is the "host":
 * UAM looks this issuer up in its host registry, fetches the public key from
 * GET /api/uam/jwks.json and checks aud, exp, jti, scope and the browser Origin.
 *
 * Development without UAM_HOST_SIGNING_JWK uses a per-process key, so a restart
 * publishes a new kid; UAM's JWKS cache fetches it on its next unknown kid.
 * Production without a configured key signs nothing.
 */
const crypto = require("crypto");

const AUDIENCE = "uam"; // UAM's verifier rejects any other audience.
const TOKEN_TTL_SECONDS = 60; // One exchange, then worthless.

function parseScopes(value) {
  return [...new Set(String(value).split(",").map(scope => scope.trim()).filter(Boolean))];
}

function thumbprint(jwk) {
  // RFC 7638: SHA-256 over the required members in lexicographic order.
  const canonical = JSON.stringify({ crv: jwk.crv, kty: jwk.kty, x: jwk.x, y: jwk.y });
  return crypto.createHash("sha256").update(canonical).digest("base64url");
}

function loadSigningKey(env) {
  const configured = env.UAM_HOST_SIGNING_JWK?.trim();
  if (configured) {
    const jwk = JSON.parse(configured);
    if (jwk?.kty !== "EC" || jwk.crv !== "P-256" || ![jwk.d, jwk.x, jwk.y].every(part => typeof part === "string")) {
      throw new Error("UAM_HOST_SIGNING_JWK must be a private EC P-256 JWK.");
    }
    const privateKey = crypto.createPrivateKey({
      key: { kty: "EC", crv: "P-256", d: jwk.d, x: jwk.x, y: jwk.y },
      format: "jwk",
    });
    return { privateKey, keyId: jwk.kid || thumbprint(jwk) };
  }
  if (env.NODE_ENV === "production") return null;
  const { privateKey } = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
  return { privateKey, keyId: `workbench-dev-${crypto.randomUUID()}` };
}

function createUamHostTokenIssuer(env = process.env, { now = Date.now, newId = crypto.randomUUID } = {}) {
  const issuer = env.UAM_HOST_ISSUER?.trim() || "workbench-local";
  const apiBase = env.UAM_API_BASE_URL?.trim() || "http://127.0.0.1:3000/uam/v1";
  const scopes = parseScopes(env.UAM_HOST_TOKEN_SCOPES ?? "bulk.submit,bulk.read");
  const key = loadSigningKey(env);
  const publicJwk = key && Object.freeze({
    ...crypto.createPublicKey(key.privateKey).export({ format: "jwk" }),
    kid: key.keyId,
    alg: "ES256",
    use: "sig",
  });
  const configured = key !== null && scopes.length > 0;

  function mint(subject) {
    if (!configured) throw new Error("UAM host token signing is not configured.");
    const issuedAt = Math.floor(now() / 1000);
    const header = { alg: "ES256", typ: "JWT", kid: key.keyId };
    const payload = {
      iss: issuer,
      aud: AUDIENCE,
      sub: subject,
      jti: newId(),
      iat: issuedAt,
      exp: issuedAt + TOKEN_TTL_SECONDS,
      // An array: UAM rejects the space-delimited OAuth string.
      scope: [...scopes],
    };
    const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
    const input = `${encode(header)}.${encode(payload)}`;
    // ieee-p1363 is the raw r||s form JWS needs; Node's default DER never verifies.
    const signature = crypto.sign("sha256", Buffer.from(input), { key: key.privateKey, dsaEncoding: "ieee-p1363" });
    return { token: `${input}.${signature.toString("base64url")}`, expiresIn: TOKEN_TTL_SECONDS };
  }

  return {
    configured,
    apiBase,
    jwks: () => ({ keys: publicJwk ? [publicJwk] : [] }),
    mint,
  };
}

module.exports = { createUamHostTokenIssuer };
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `node --test test/uamHostToken.test.js`
Expected: PASS, 6 tests.

- [ ] **Step 6: Commit**

```bash
git add .gitignore backend/src/uam/hostToken.js backend/test/uamHostToken.test.js
git commit -m "feat(uam): sign one-time host tokens for the UAM portal"
```

---

### Task 2: UAM routes, module registration and registry file (backend)

**Files:**
- Create: `backend/src/routes/uam.routes.js`
- Modify: `backend/src/app.js`
- Modify: `backend/src/config/modules.json`
- Modify: `backend/.env.example`
- Create: `deploy/uam/hosts.workbench-local.json`
- Test: `backend/test/uamRoutes.integration.test.js`

- [ ] **Step 1: Write the failing test**

Create `backend/test/uamRoutes.integration.test.js`:

```js
// Real Express/gateway wiring for the UAM host-token routes. No UAM backend is
// contacted: the test only checks what the workbench signs and publishes.
const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs");
const http = require("node:http");
const os = require("node:os");
const path = require("node:path");

function request(port, route, method = "GET") {
  return new Promise((resolve, reject) => {
    const req = http.request({ port, path: route, method }, res => {
      let response = "";
      res.on("data", chunk => { response += chunk; });
      res.on("end", () => resolve({ status: res.statusCode, headers: res.headers,
        body: response ? JSON.parse(response) : null }));
    });
    req.on("error", reject);
    req.end();
  });
}

async function withApp(t, { authenticated = true, env: extra = {} } = {}, run) {
  const env = { ...process.env };
  const src = path.join(__dirname, "../src") + path.sep;
  for (const key of Object.keys(require.cache)) if (key.startsWith(src)) delete require.cache[key];
  process.env.BYPASS_AUTH = String(authenticated);
  process.env.AUTH_PROVIDERS = "";
  delete process.env.ENTRA_DEV_DEFAULT_ROLE;
  delete process.env.REDIS_URL;
  for (const key of ["UAM_HOST_SIGNING_JWK", "UAM_HOST_ISSUER", "UAM_HOST_TOKEN_SCOPES", "UAM_API_BASE_URL", "MODULES_CONFIG_PATH"]) delete process.env[key];
  Object.assign(process.env, extra);
  t.mock.method(console, "warn", () => {});
  t.mock.method(console, "log", () => {});
  const { createApp } = require("../src/app");
  const { app, gateway } = createApp({ env: { CORS_ORIGIN: "http://localhost:5173" }, watch: false });
  let server;
  try {
    server = app.listen(0);
    await new Promise(resolve => server.once("listening", resolve));
    await run(server.address().port);
  } finally {
    gateway.stop();
    if (server) await new Promise(resolve => server.close(resolve));
    for (const key of Object.keys(process.env)) if (!(key in env)) delete process.env[key];
    Object.assign(process.env, env);
  }
}

function verifiesAgainst(jwks, token) {
  const [header, payload, signature] = token.split(".");
  const { kid } = JSON.parse(Buffer.from(header, "base64url"));
  const jwk = jwks.keys.find(key => key.kid === kid);
  if (!jwk) return false;
  return crypto.verify("sha256", Buffer.from(`${header}.${payload}`),
    { key: crypto.createPublicKey({ key: jwk, format: "jwk" }), dsaEncoding: "ieee-p1363" },
    Buffer.from(signature, "base64url"));
}

test("host tokens need a signed-in user; the JWKS is public", async t => {
  await withApp(t, { authenticated: false }, async port => {
    assert.equal((await request(port, "/api/uam/host-token", "POST")).status, 401);
    const jwks = await request(port, "/api/uam/jwks.json");
    assert.equal(jwks.status, 200);
    assert.equal(jwks.body.keys.length, 1);
    assert.equal(jwks.body.keys[0].d, undefined);
  });
});

test("a signed-in user receives a verifiable one-time token and the UAM API base", async t => {
  await withApp(t, {}, async port => {
    const response = await request(port, "/api/uam/host-token", "POST");
    assert.equal(response.status, 200);
    assert.equal(response.headers["cache-control"], "no-store");
    assert.equal(response.body.expiresIn, 60);
    assert.equal(response.body.apiBase, "http://127.0.0.1:3000/uam/v1");
    const payload = JSON.parse(Buffer.from(response.body.token.split(".")[1], "base64url"));
    assert.equal(payload.sub, "bypass:00000000-bypass-user-0000-000000000000");
    assert.equal(payload.aud, "uam");
    const jwks = (await request(port, "/api/uam/jwks.json")).body;
    assert.ok(verifiesAgainst(jwks, response.body.token));
  });
});

test("users who cannot see the UAM module get no token", async t => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "workbench-uam-registry-"));
  const file = path.join(directory, "modules.json");
  fs.writeFileSync(file, JSON.stringify({ personas: [{ key: "sup", label: "Supervisor" }, { key: "ta", label: "Trading Adviser" }],
    modules: [{ key: "uam", path: "/clients/uam", roles: ["sup"] }] }));
  try {
    await withApp(t, { env: { MODULES_CONFIG_PATH: file, BYPASS_USER_ROLES: "ta" } }, async port => {
      const response = await request(port, "/api/uam/host-token", "POST");
      assert.equal(response.status, 403);
      assert.equal(response.body.code, "FORBIDDEN");
    });
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});

test("production without a signing key answers 503 instead of signing", async t => {
  await withApp(t, { env: { NODE_ENV: "production" } }, async port => {
    const response = await request(port, "/api/uam/host-token", "POST");
    assert.equal(response.status, 503);
    assert.equal(response.body.code, "UAM_NOT_CONFIGURED");
    assert.deepEqual((await request(port, "/api/uam/jwks.json")).body, { keys: [] });
  });
});
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `node --test test/uamRoutes.integration.test.js`
Expected: FAIL — the routes answer 404 (`NOT_FOUND`), so the first assertion `401` fails.

- [ ] **Step 3: Implement the router**

Create `backend/src/routes/uam.routes.js`:

```js
const express = require("express");
const { requireAuth } = require("../auth/auth");
const { getModulesForRoles } = require("../modules/moduleRegistry");
const { sendError } = require("../gateway/errors");
const { createUamHostTokenIssuer } = require("../uam/hostToken");

// Must equal the "uam" entry in config/modules.json: token access follows the
// same role filter as the sidebar, but is enforced here on the server.
const UAM_MODULE_KEY = "uam";

const router = express.Router();
const issuer = createUamHostTokenIssuer();

// GET /api/uam/jwks.json - public on purpose: the UAM backend fetches it
// server-to-server to verify host tokens. Contains public key material only.
router.get("/jwks.json", (req, res) => {
  res.set("Cache-Control", "no-store");
  res.json(issuer.jwks());
});

// POST /api/uam/host-token -> { token, expiresIn, apiBase }
// One-time token for <uam-customer-portal>; the browser exchanges it at
// `${apiBase}/session`. Never logged, never cached.
router.post("/host-token", requireAuth, (req, res) => {
  const visible = getModulesForRoles(req.user.roles || []).some(module => module.key === UAM_MODULE_KEY);
  if (!visible) return sendError(res, 403, "FORBIDDEN", "The UAM Customer Portal is not available to this user.");
  if (!issuer.configured) return sendError(res, 503, "UAM_NOT_CONFIGURED", "UAM host token signing is not configured.");
  const { token, expiresIn } = issuer.mint(`${req.user.provider}:${req.user.oid}`);
  res.set("Cache-Control", "no-store");
  res.json({ token, expiresIn, apiBase: issuer.apiBase });
});

module.exports = router;
```

- [ ] **Step 4: Mount it**

In `backend/src/app.js`, after `const notificationsRoutes = require("./routes/notifications.routes");` add:

```js
const uamRoutes = require("./routes/uam.routes");
```

and after `a.use("/api/notifications", notificationsRoutes);` add:

```js
      a.use("/api/uam", uamRoutes);
```

- [ ] **Step 5: Register the module**

In `backend/src/config/modules.json`, after the `master-search` line add:

```json
    { "key": "uam", "label": "UAM Customer Portal", "abbr": "UA", "group": "Clients", "order": 13, "path": "/clients/uam", "type": "federated", "manifestUrl": "http://localhost:5179/manifest.json", "roles": ["*"] },
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `node --test test/uamRoutes.integration.test.js`
Expected: PASS, 4 tests.

- [ ] **Step 7: Document the variables**

Append to `backend/.env.example`:

```dotenv

# --- UAM Customer Portal (mfe-uam) ---
# The workbench signs one-time ES256 host tokens that <uam-customer-portal>
# exchanges at the UAM backend (POST /api/uam/host-token), and publishes the
# public key at GET /api/uam/jwks.json. The UAM backend must list this issuer,
# the shell origin and that JWKS URL in its host registry - for local
# development see deploy/uam/hosts.workbench-local.json.
UAM_HOST_ISSUER=workbench-local
# Browser-facing UAM API base returned with each token.
UAM_API_BASE_URL=http://127.0.0.1:3000/uam/v1
# Comma-separated; intersected with the registry's scopes by UAM.
UAM_HOST_TOKEN_SCOPES=bulk.submit,bulk.read
# Private EC P-256 JWK (one line of JSON) from a secret store. Empty in
# development uses a per-process key; empty in production disables tokens.
UAM_HOST_SIGNING_JWK=
```

- [ ] **Step 8: Ship the local UAM host registry**

Create `deploy/uam/hosts.workbench-local.json`:

```json
{
  "hosts": [
    {
      "origin": "http://localhost:5173",
      "issuer": "workbench-local",
      "jwksUri": "http://127.0.0.1:4000/api/uam/jwks.json",
      "scopes": ["bulk.submit", "bulk.read"]
    }
  ]
}
```

The UAM backend reads it when started with `UAM_HOST_REGISTRY_PATH=<absolute path to this file>`. Its `origin` is compared with `!==`: open the shell as `localhost:5173`, not `127.0.0.1:5173`.

- [ ] **Step 9: Run the whole backend suite**

Run: `node --test`
Expected: every test passes except the four existing TODO session regressions documented in `README.md` (they are reported as `todo`, not failures). `config.integrity.test.js` must stay green with the new module.

- [ ] **Step 10: Commit**

```bash
git add backend/src/routes/uam.routes.js backend/src/app.js backend/src/config/modules.json backend/.env.example backend/test/uamRoutes.integration.test.js deploy/uam/hosts.workbench-local.json
git commit -m "feat(uam): host-token and JWKS routes, register the UAM module"
```

---

### Task 3: `mfe-uam` package skeleton and vendored bundle

**Files:**
- Create: `mfe-uam/package.json`, `mfe-uam/package-lock.json`, `mfe-uam/mfe.config.json`
- Create (copied verbatim from `mfe-mastersearch/`): `src/contracts.js`, `scripts/generate-manifest.mjs`, `scripts/verify-contract.mjs`, `test/contract.test.js`, `Dockerfile`, `nginx.conf`, `.dockerignore`
- Create: `mfe-uam/scripts/sync-uam.mjs`, `mfe-uam/vendor/uam.js`, `mfe-uam/vendor/uam.source.json`
- Modify: `.gitignore`

- [ ] **Step 1: Create `mfe-uam/package.json`**

```json
{
  "name": "mfe-uam",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "scripts": {
    "dev": "npm run build && vite preview --port 5179 --strictPort",
    "build": "vite build && node scripts/generate-manifest.mjs && node scripts/verify-contract.mjs",
    "preview": "vite preview --port 5179",
    "test": "node --test",
    "test:contract": "node --test test/contract.test.js",
    "test:artifact": "node scripts/verify-contract.mjs",
    "vendor:sync": "node scripts/sync-uam.mjs"
  },
  "devDependencies": {
    "vite": "^8.3.0"
  }
}
```

No React dependency: the wrapper has no JSX, and React ships inside `vendor/uam.js`.

- [ ] **Step 2: Create `mfe-uam/mfe.config.json`**

```json
{
  "name": "mfe-uam",
  "moduleKey": "uam",
  "basePath": "/clients/uam",
  "contractVersion": 1,
  "apiPrefixes": ["/uam/host-token"]
}
```

The portal calls the UAM backend with its own client; the shell's `apiClient` is used only for the host token.

- [ ] **Step 3: Copy the contract files verbatim**

From the repository root:

```bash
mkdir -p mfe-uam/src mfe-uam/scripts mfe-uam/test mfe-uam/vendor
cp mfe-mastersearch/src/contracts.js mfe-uam/src/contracts.js
cp mfe-mastersearch/scripts/generate-manifest.mjs mfe-uam/scripts/generate-manifest.mjs
cp mfe-mastersearch/scripts/verify-contract.mjs mfe-uam/scripts/verify-contract.mjs
cp mfe-mastersearch/test/contract.test.js mfe-uam/test/contract.test.js
cp mfe-mastersearch/Dockerfile mfe-mastersearch/nginx.conf mfe-mastersearch/.dockerignore mfe-uam/
```

- [ ] **Step 4: Let the artifact check import a bundle that defines custom elements**

In `mfe-uam/scripts/verify-contract.mjs`, replace

```js
// Import actual JS instead of scanning strings: React error text contains
// import('./MyComponent') examples, which are not real dependencies.
const remote = await import(pathToFileURL(join(dist, manifest.entry)).href);
```

with

```js
// vendor/uam.js defines its custom elements as it loads, and Node has no DOM.
// Give it the two globals it touches at load; the browser supplies the real ones.
globalThis.HTMLElement ??= class {};
globalThis.customElements ??= (() => {
  const defined = new Map();
  return { get: name => defined.get(name), define: (name, constructor) => { defined.set(name, constructor); } };
})();
// Import actual JS instead of scanning strings: React error text contains
// import('./MyComponent') examples, which are not real dependencies.
const remote = await import(pathToFileURL(join(dist, manifest.entry)).href);
```

- [ ] **Step 5: Add the vendor sync script**

Create `mfe-uam/scripts/sync-uam.mjs`:

```js
// Copies a built UAM Portal bundle into vendor/ and records where it came from.
// Usage, from mfe-uam/:
//   npm run vendor:sync -- "<UAM repo>/UAM Customer Micro Frontend/dist/uam.js"
// Build it first in the UAM repository with `npm run build`.
import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const source = process.argv[2];
if (!source) {
  console.error("Usage: npm run vendor:sync -- <path to UAM Customer Micro Frontend/dist/uam.js>");
  process.exit(1);
}
const from = resolve(source);
const bytes = readFileSync(from);
if (!bytes.includes("uam-customer-portal")) throw new Error(from + " does not define <uam-customer-portal>.");

function git(...args) {
  try { return execFileSync("git", ["-C", dirname(from), ...args], { encoding: "utf8" }).trim(); }
  catch { return null; }
}
const commit = git("rev-parse", "HEAD");
// dist/ is ignored in the UAM repository, so this reports uncommitted front-end source only.
const status = commit === null ? null : git("status", "--porcelain", "--", "..");

const root = fileURLToPath(new URL("../", import.meta.url));
writeFileSync(join(root, "vendor/uam.js"), bytes);
const record = {
  sourceCommit: commit,
  sourceTreeDirty: status === null ? null : status !== "",
  sha384: "sha384-" + createHash("sha384").update(bytes).digest("base64"),
  syncedAt: new Date().toISOString(),
};
writeFileSync(join(root, "vendor/uam.source.json"), JSON.stringify(record, null, 2) + "\n");
console.log("Synced vendor/uam.js from " + (commit ?? "an unknown commit") + (record.sourceTreeDirty ? " (dirty source tree)" : ""));
```

- [ ] **Step 6: Keep the sync script versioned**

In `.gitignore`, after `!/mfe-*/scripts/verify-contract.mjs` add:

```gitignore
!/mfe-uam/scripts/sync-uam.mjs
```

- [ ] **Step 7: Install and vendor the current UAM build**

From `mfe-uam/`:

```bash
npm install
npm run vendor:sync -- "../../../uam-customer-portal/UAM Customer Micro Frontend/dist/uam.js"
```

Expected: `package-lock.json` created with `"name": "mfe-uam"`; output `Synced vendor/uam.js from ac2e496…` without `(dirty source tree)`; `vendor/uam.source.json` written.

- [ ] **Step 8: Run the copied contract tests**

Run: `node --test test/contract.test.js`
Expected: PASS, 9 tests (package identity, mount validation, API boundary, HTTP preservation, cancellation, lifecycle, render failure, import boundary).

- [ ] **Step 9: Commit**

```bash
git add .gitignore mfe-uam/package.json mfe-uam/package-lock.json mfe-uam/mfe.config.json mfe-uam/src/contracts.js mfe-uam/scripts mfe-uam/test/contract.test.js mfe-uam/Dockerfile mfe-uam/nginx.conf mfe-uam/.dockerignore mfe-uam/vendor
git commit -m "feat(mfe-uam): package skeleton with the vendored UAM portal bundle"
```

---

### Task 4: The portal bridge and entry

**Files:**
- Create: `mfe-uam/src/portalRoot.js`, `mfe-uam/src/entry.js`, `mfe-uam/vite.config.js`
- Test: `mfe-uam/test/portalRoot.test.js`

- [ ] **Step 1: Write the failing test**

Create `mfe-uam/test/portalRoot.test.js`:

```js
import test from "node:test";
import assert from "node:assert/strict";
import { createPortalRoot, HOST_TOKEN_PATH } from "../src/portalRoot.js";

function fakeDocument() {
  return {
    createElement(tagName) {
      const listeners = new Map();
      return {
        tagName, attributes: {}, style: {}, textContent: "", hostToken: undefined, parent: null,
        setAttribute(name, value) { this.attributes[name] = String(value); },
        addEventListener(type, listener) { listeners.set(type, [...(listeners.get(type) || []), listener]); },
        dispatch(type, detail) { for (const listener of listeners.get(type) || []) listener({ type, detail }); },
        remove() { this.parent?.children.splice(this.parent.children.indexOf(this), 1); this.parent = null; },
      };
    },
  };
}

function fakeContainer() {
  return { children: [], append(child) { child.parent = this; this.children.push(child); } };
}

function tokenClient(...responses) {
  const calls = [];
  return {
    calls,
    post: async path => {
      calls.push(path);
      const next = responses.shift();
      if (next instanceof Error) throw next;
      return { data: next };
    },
  };
}

const settle = () => new Promise(resolve => setImmediate(resolve));
const token = (value, apiBase = "http://uam.test/uam/v1") => ({ token: value, expiresIn: 60, apiBase });

test("mounts an embedded portal configured from the first host token", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"));
  createPortalRoot(container, { document: fakeDocument(), tagName: "uam-customer-portal" }).render({ apiClient });
  await settle();
  const [element] = container.children;
  assert.equal(element.tagName, "uam-customer-portal");
  assert.deepEqual(element.attributes, { "auth-mode": "embedded", locale: "en-SG", "api-base": "http://uam.test/uam/v1" });
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  assert.equal(element.hostToken, "t1");
  assert.deepEqual(apiClient.calls, [HOST_TOKEN_PATH]);
});

test("every later request gets a fresh one-time token", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"), token("t2"), token("t3"));
  createPortalRoot(container, { document: fakeDocument() }).render({ apiClient });
  await settle();
  const [element] = container.children;
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  element.dispatch("uam:host-token-requested", { reasonCode: "ACCESS_TOKEN_EXPIRED" });
  await settle();
  assert.equal(element.hostToken, "t2");
  element.dispatch("uam:host-token-requested", { reasonCode: "MANUAL_RETRY" });
  await settle();
  assert.equal(element.hostToken, "t3");
  assert.deepEqual(apiClient.calls, [HOST_TOKEN_PATH, HOST_TOKEN_PATH, HOST_TOKEN_PATH]);
});

test("unmount removes the portal and stops answering it", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"), token("t2"));
  const root = createPortalRoot(container, { document: fakeDocument() });
  root.render({ apiClient });
  await settle();
  const [element] = container.children;
  root.unmount();
  assert.equal(container.children.length, 0);
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  assert.equal(element.hostToken, undefined);
});

test("a token that arrives after unmount never creates the portal", async () => {
  const container = fakeContainer();
  let release;
  const apiClient = { post: () => new Promise(resolve => { release = resolve; }) };
  const root = createPortalRoot(container, { document: fakeDocument() });
  root.render({ apiClient });
  root.unmount();
  release({ data: token("t1") });
  await settle();
  assert.equal(container.children.length, 0);
});

test("a refused token shows an access message instead of the portal", async () => {
  const container = fakeContainer();
  const refused = Object.assign(new Error("Forbidden"), { response: { status: 403 } });
  createPortalRoot(container, { document: fakeDocument() }).render({ apiClient: tokenClient(refused) });
  await settle();
  const [notice] = container.children;
  assert.equal(notice.tagName, "p");
  assert.equal(notice.attributes.role, "alert");
  assert.match(notice.textContent, /do not have access/);
});

test("an unavailable or malformed token response shows a neutral message", async () => {
  for (const response of [Object.assign(new Error("Unavailable"), { response: { status: 503 } }), { token: 1 }]) {
    const container = fakeContainer();
    createPortalRoot(container, { document: fakeDocument() }).render({ apiClient: tokenClient(response) });
    await settle();
    assert.match(container.children[0].textContent, /unavailable/);
  }
});
```

- [ ] **Step 2: Run the test to verify it fails**

Run (from `mfe-uam/`): `node --test test/portalRoot.test.js`
Expected: FAIL — `Cannot find module '…/src/portalRoot.js'`.

- [ ] **Step 3: Implement the bridge**

Create `mfe-uam/src/portalRoot.js`:

```js
// Bridges the shell's contract-v1 root to <uam-customer-portal>. The element owns
// its React root, shadow DOM and UAM session; this bridge only creates it, answers
// its host-token requests from the workbench backend, and removes it again.
export const HOST_TOKEN_PATH = "/uam/host-token";
const LOCALE = "en-SG";

async function fetchHostToken(apiClient) {
  const { data } = await apiClient.post(HOST_TOKEN_PATH);
  if (typeof data?.token !== "string" || typeof data?.apiBase !== "string") {
    throw new Error("Malformed UAM host token response.");
  }
  return data;
}

export function createPortalRoot(container, { tagName = "uam-customer-portal", document = globalThis.document } = {}) {
  let disposed = false;
  let element;
  let notice;

  function showNotice(text) {
    notice = document.createElement("p");
    notice.setAttribute("role", "alert");
    notice.style.color = "var(--wb-n600, #5a5a6e)";
    notice.textContent = text;
    container.append(notice);
  }

  function mountPortal(apiClient, first) {
    // The first token also tells us where UAM lives; api-base is read only on connect.
    let unused = first.token;
    const portal = document.createElement(tagName);
    portal.setAttribute("auth-mode", "embedded");
    portal.setAttribute("locale", LOCALE);
    portal.setAttribute("api-base", first.apiBase);
    // Registered before connecting: the Portal asks for its first token on connect.
    portal.addEventListener("uam:host-token-requested", () => {
      if (disposed) return;
      const reuse = unused;
      unused = undefined;
      const next = reuse !== undefined ? Promise.resolve(reuse) : fetchHostToken(apiClient).then(data => data.token);
      // On failure the Portal times the request out and offers its own retry.
      next.then(hostToken => { if (!disposed) portal.hostToken = hostToken; }, () => {});
    });
    element = portal;
    container.append(portal);
  }

  return {
    render({ apiClient }) {
      fetchHostToken(apiClient).then(
        first => { if (!disposed) mountPortal(apiClient, first); },
        error => {
          if (disposed) return;
          showNotice(error?.response?.status === 403
            ? "You do not have access to the UAM Customer Portal."
            : "The UAM Customer Portal is unavailable. Try again later.");
        },
      );
    },
    unmount() {
      disposed = true;
      element?.remove();
      notice?.remove();
      element = undefined;
      notice = undefined;
    },
  };
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `node --test test/portalRoot.test.js`
Expected: PASS, 6 tests.

- [ ] **Step 5: Add the entry**

Create `mfe-uam/src/entry.js`:

```js
// Contract v1 entry. The UAM Portal arrives prebuilt in vendor/uam.js (see
// vendor/uam.source.json); importing it defines <uam-customer-portal>.
import { PORTAL_TAG } from "../vendor/uam.js";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts.js";
import { createPortalRoot } from "./portalRoot.js";

export const contractVersion = version;
const lifecycle = createMfeLifecycle({
  definition,
  createRoot: container => createPortalRoot(container, { tagName: PORTAL_TAG }),
  render: props => props,
});

export function mount(container, props = {}) { lifecycle.mount(container, props); }
export function unmount(container) { lifecycle.unmount(container); }
```

`createMfeLifecycle` passes `{ apiClient, navigate, pathname, roles }` (with the scoped, abort-on-unmount `apiClient`) to `root.render`; `render: props => props` hands them to the bridge unchanged.

- [ ] **Step 6: Add the Vite build**

Create `mfe-uam/vite.config.js`:

```js
import { defineConfig } from "vite";

// No React plugin: this wrapper has no JSX, and React ships inside vendor/uam.js.
// One self-contained ES bundle, as the shell's Blob-URL loader requires.
export default defineConfig({
  define: { "process.env.NODE_ENV": JSON.stringify("production") },
  build: {
    lib: { entry: "src/entry.js", formats: ["es"], fileName: () => "mount.js" },
    rollupOptions: { output: { entryFileNames: "mount.[hash].js", inlineDynamicImports: true } },
    outDir: "dist",
  },
  server: { host: "0.0.0.0", port: 5179, cors: true },
  preview: { host: "0.0.0.0", port: 5179, cors: true },
});
```

- [ ] **Step 7: Build and verify the artifact**

Run: `npm test && npm run build`
Expected: 15 tests pass; build prints `Wrote mfe-uam manifest (contract v1)` and `PASS mfe-uam: identity, contract v1, single bundle and SHA-384`; `dist/` holds exactly `manifest.json` and one `mount.<hash>.js`.

- [ ] **Step 8: Commit**

```bash
git add mfe-uam/src/portalRoot.js mfe-uam/src/entry.js mfe-uam/vite.config.js mfe-uam/test/portalRoot.test.js
git commit -m "feat(mfe-uam): mount the UAM portal with workbench host tokens"
```

---

### Task 5: Shell wiring and repository checks

**Files:**
- Modify: `docker-compose.yml`, `backend/test/mfeNaming.test.js`, `scripts/verify-remotes.mjs`, `scripts/test-all.ps1`

- [ ] **Step 1: Extend the naming test first**

In `backend/test/mfeNaming.test.js`, after the `mfe-reporting` entry add:

```js
  { name: "mfe-uam", key: "uam", route: "/clients/uam", port: 5179 },
```

Run (from `backend/`): `node --test test/mfeNaming.test.js`
Expected: FAIL — the Compose regex finds no `mfe-uam` service.

- [ ] **Step 2: Add the Compose service**

In `docker-compose.yml`, after the `mfe-reporting` service add:

```yaml

  # UAM Customer Portal: a contract-v1 wrapper around the <uam-customer-portal>
  # bundle built in the UAM repository (mfe-uam/vendor/uam.js). The UAM backend
  # is not part of this stack; see README "UAM Customer Portal".
  mfe-uam:
    build: ./mfe-uam
    ports:
      - "5179:80"
```

Run: `node --test test/mfeNaming.test.js`
Expected: PASS.

- [ ] **Step 3: Include `mfe-uam` in the repository-wide checks**

In `scripts/verify-remotes.mjs`, after `["report", "mfe-reporting"],` add:

```js
  ["uam", "mfe-uam"],
```

In `scripts/test-all.ps1`, change

```powershell
  $remotes = @('mfe-client360', 'mfe-inhousesystems', 'mfe-mastersearch', 'mfe-pif', 'mfe-reporting')
```

to

```powershell
  $remotes = @('mfe-client360', 'mfe-inhousesystems', 'mfe-mastersearch', 'mfe-pif', 'mfe-reporting', 'mfe-uam')
```

- [ ] **Step 4: Validate**

Run: `docker compose config --quiet` (root; expected: no output, exit 0) and `node --test` (backend; expected as in Task 2 Step 9). `node scripts/verify-remotes.mjs` needs every remote built; when only `mfe-uam` is built, run its own artifact check instead: `npm run test:artifact` in `mfe-uam/` (expected `PASS mfe-uam …`).

- [ ] **Step 5: Commit**

```bash
git add docker-compose.yml backend/test/mfeNaming.test.js scripts/verify-remotes.mjs scripts/test-all.ps1
git commit -m "chore(mfe-uam): Compose service and repository-wide checks"
```

---

### Task 6: Documentation

**Files:**
- Modify: `README.md`, `AGENTS.md`

- [ ] **Step 1: README — naming, package list and ports**

- In "MFE naming convention", change the list `` `mfe-pif` and `mfe-reporting` `` to `` `mfe-pif`, `mfe-reporting` and `mfe-uam` ``.
- In "Independent MFE operation", change "The five UI packages—`mfe-client360`, `mfe-inhousesystems`, `mfe-mastersearch`, `mfe-pif` and `mfe-reporting`—" to "The six UI packages—`mfe-client360`, `mfe-inhousesystems`, `mfe-mastersearch`, `mfe-pif`, `mfe-reporting` and `mfe-uam`—".
- In the Quick start port table, after the `mfe-reporting` row add:

```markdown
| `http://localhost:5179` | `mfe-uam` | UAM Customer Portal remote UI (UAM backend runs separately on `127.0.0.1:3000`) |
```

- In "The integrated client modules" table, after the Master Search row add:

```markdown
| UAM Customer Portal | `/clients/uam` | `mfe-uam/` | The UAM Portal from the UAM repository, signed in with a workbench host token; bulk upload and the other UAM pages talk to the separate UAM backend. |
```

- [ ] **Step 2: README — new section before "## Adding a new MFE, step by step"**

~~~markdown
## UAM Customer Portal (`mfe-uam`)

`mfe-uam` is a thin contract-v1 wrapper. The portal itself, `<uam-customer-portal>`, is built in the UAM repository (`uam-customer-portal/UAM Customer Micro Frontend`) and copied into `mfe-uam/vendor/uam.js`; `vendor/uam.source.json` records the source commit and SHA-384. Do not edit `vendor/uam.js` here — change the UAM repository and sync again.

Sign-in runs through the workbench. On mount the wrapper calls `POST /api/uam/host-token`; the backend checks that the user can see the `uam` module and signs a one-time ES256 host JWT (60 s, `aud: "uam"`, `sub: <provider>:<oid>`, `scope` from `UAM_HOST_TOKEN_SCOPES`). The portal exchanges it at `<UAM_API_BASE_URL>/session` and asks again whenever its UAM session needs renewing. The UAM backend verifies the token with `GET /api/uam/jwks.json` and accepts it only when its host registry lists the issuer, the JWKS URL and the shell origin. Code: `backend/src/uam/hostToken.js`, `backend/src/routes/uam.routes.js`, `mfe-uam/src/portalRoot.js`.

| Variable (`backend/.env`) | Default | Meaning |
| --- | --- | --- |
| `UAM_HOST_ISSUER` | `workbench-local` | `iss`; must equal `issuer` in the UAM host registry |
| `UAM_API_BASE_URL` | `http://127.0.0.1:3000/uam/v1` | Browser-facing UAM API base, returned with each token |
| `UAM_HOST_TOKEN_SCOPES` | `bulk.submit,bulk.read` | Asserted scopes; UAM intersects them with the registry |
| `UAM_HOST_SIGNING_JWK` | empty | Private EC P-256 JWK from a secret store. Empty in development: a new key per process. Empty in production: the route returns 503 |

Run locally (UAM backend from the UAM repository, everything else from here):

1. Start the UAM backend with this repository's registry, for example from `UAM Customer Backend/`: `node --env-file=.env --env-file=<file containing UAM_HOST_REGISTRY_PATH=<absolute path to deploy/uam/hosts.workbench-local.json>> src/main.ts`. Its database and CMP settings stay as documented in the UAM repository.
2. Start the workbench (Compose or direct). The UAM backend must reach `http://127.0.0.1:4000/api/uam/jwks.json`.
3. Open `http://localhost:5173/clients/uam` — `localhost`, not `127.0.0.1`: UAM compares the browser origin exactly.

Update the portal after a UAM release:

```powershell
# In the UAM repository, UAM Customer Micro Frontend/
npm run build
# In workbench_appshell/mfe-uam/
npm run vendor:sync -- "<UAM repo>/UAM Customer Micro Frontend/dist/uam.js"
npm test
npm run build
# From workbench_appshell/
docker compose up -d --build --no-deps mfe-uam
```

Known limits: the portal keeps its own page navigation inside the module (the shell URL stays `/clients/uam`); each mount starts a new UAM session; UAM's own permissions are still the legacy host-scope rules of the running UAM server; a deployed environment needs its own registry file, a real signing key and an HTTPS UAM API base.
~~~

- [ ] **Step 3: AGENTS.md**

- In "Repository overview", change "five independently built React remotes" to "six independently built remotes (five React packages plus the `mfe-uam` wrapper around the prebuilt UAM Portal)".
- In "Repository structure", after the `mfe-reporting/` line add `mfe-uam/                       Contract-v1 wrapper around the vendored UAM Portal bundle`.
- In the naming paragraph, change "(current features: client360, inhousesystems, mastersearch, pif, reporting)" to "(current features: client360, inhousesystems, mastersearch, pif, reporting, uam)".
- In "Architecture and boundaries", add a bullet: "`/api/uam` signs one-time ES256 host tokens for `<uam-customer-portal>` (`uam/hostToken.js`, `routes/uam.routes.js`) and publishes their JWKS without authentication; the UAM backend is a separate service that trusts this issuer through `deploy/uam/hosts.workbench-local.json`. `mfe-uam/vendor/uam.js` is copied from the UAM repository with `npm run vendor:sync`; never edit it here."

- [ ] **Step 4: Commit**

```bash
git add README.md AGENTS.md
git commit -m "docs(mfe-uam): document the UAM Customer Portal module"
```

---

### Task 7: End-to-end check in the browser

Needs ports 5173 (shell), 4000 (workbench backend), 5179 (`mfe-uam`) and 3000 (UAM backend). Any other process on 5173 or 3000 (for example UAM's own mock host or another UAM backend) must be stopped first — ask its owner.

- [ ] **Step 1: Start the four processes**

- UAM backend, from `UAM Customer Backend/`: its usual env file plus a second env file that sets only `UAM_HOST_REGISTRY_PATH` to the absolute path of `deploy/uam/hosts.workbench-local.json` (later `--env-file` values win).
- Workbench backend with `BYPASS_AUTH=true`, `AUTH_PROVIDERS=` and no `REDIS_URL` (local only), listening on 4000.
- Workbench shell: `npm run dev` in `frontend/` with `VITE_BYPASS_AUTH=true` in the process environment (it overrides `.env`).
- `mfe-uam`: `npm run dev` (build + preview on 5179).

- [ ] **Step 2: Verify**

Open `http://localhost:5173/clients/uam` and check:

- The sidebar shows **Clients → UAM Customer Portal**.
- Network: `GET http://localhost:5179/manifest.json` 200; `POST /api/uam/host-token` 200; `POST http://127.0.0.1:3000/uam/v1/session` 2xx; UAM backend fetched `/api/uam/jwks.json`.
- The portal renders inside the module area (shadow root of `uam-customer-portal` has content; no `uam:error` in the console).
- Navigating to another module and back removes the old element and mounts a fresh one.
- Screenshot as evidence.

- [ ] **Step 3: Restore**

Stop the four processes and restart whatever was stopped in the preamble.
