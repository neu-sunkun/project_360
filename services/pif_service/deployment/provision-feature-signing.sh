#!/usr/bin/env bash
# Provisions pif-service's feature-protocol signing key and adds its public key to the shared feature trust registry
# in one namespace.
#
#   deployment/provision-feature-signing.sh [namespace]      (default: dev)
#
# - Secret pif-service-feature-signing (key signing.jwk): pif-service's private P-256 JWK. Created once; an existing
#   Secret is kept, never rotated or overwritten by this script.
# - ConfigMap workbench-feature-trust (key trust.json): the shared registry. It must list exactly gateway, client360,
#   mastersearch, inhousesystems and export, optionally with pif-service; anything else is refused before anything is
#   written. Only the pif-service entry is added or replaced (with the Secret's public key); the other entries, the
#   ConfigMap's other data keys, labels and annotations are kept. When the registry already matches, nothing is applied.
#
# Prints only the pif-service public key thumbprint (RFC 7638). The private key is generated in a mode-600 temporary
# file, handed to kubectl and deleted; it is never printed. Needs kubectl (logged in to the cluster) and node.
# Run before the coordinated EKS releases that require the six-entry registry (see README).
set -euo pipefail

ns="${1:-dev}"
secret=pif-service-feature-signing
registry=workbench-feature-trust
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
umask 077

command -v kubectl >/dev/null && command -v node >/dev/null || { echo "kubectl and node are required" >&2; exit 1; }

# Checks a registry (and, when given, a private signing key), or builds the new ConfigMap.
#   check <configmap.json>
#   build <configmap.json> <signing.jwk> <out.json>  -> writes out.json only when the registry must change
registry_tool() {
  node -e '
    const fs = require("fs"), crypto = require("crypto");
    const [mode, cmFile, signingFile, outFile] = process.argv.slice(1);
    const fail = m => { console.error(m); process.exit(1); };
    const peers = ["gateway", "client360", "mastersearch", "inhousesystems", "export"];
    const thumb = k => crypto.createHash("sha256")
      .update(JSON.stringify({ crv: k.crv, kty: k.kty, x: k.x, y: k.y })).digest("base64url");
    const isPublic = k => k && typeof k === "object" && k.kty === "EC" && k.crv === "P-256"
      && typeof k.x === "string" && typeof k.y === "string" && !("d" in k);
    const validate = trust => {
      const seen = new Set();
      for (const [name, k] of Object.entries(trust)) {
        if (!isPublic(k)) fail("registry entry " + name + " is not a public P-256 JWK");
        if (seen.has(thumb(k))) fail("registry entry " + name + " duplicates another key");
        seen.add(thumb(k));
      }
    };
    let cm, trust;
    try { cm = JSON.parse(fs.readFileSync(cmFile, "utf8")); trust = JSON.parse(cm.data["trust.json"]); }
    catch (e) { fail("ConfigMap has no readable trust.json"); }
    if (!trust || typeof trust !== "object" || Array.isArray(trust)) fail("trust.json is not a JSON object");
    const names = Object.keys(trust).filter(n => n !== "pif-service").sort();
    if (JSON.stringify(names) !== JSON.stringify([...peers].sort()))
      fail("trust.json must list exactly " + peers.join(", ") + " (and optionally pif-service)");
    validate(trust);
    if (mode === "check") process.exit(0);

    let signing;
    try { signing = JSON.parse(fs.readFileSync(signingFile, "utf8")); } catch (e) { fail("signing.jwk is unreadable"); }
    if (signing.kty !== "EC" || signing.crv !== "P-256" || typeof signing.d !== "string"
        || typeof signing.x !== "string" || typeof signing.y !== "string") fail("signing.jwk is not a private P-256 key");
    const pub = { kty: "EC", crv: "P-256", x: signing.x, y: signing.y };
    const next = {};
    for (const [name, k] of Object.entries(trust)) next[name] = name === "pif-service" ? pub : k;
    if (!("pif-service" in next)) next["pif-service"] = pub;
    validate(next);
    for (const p of peers) if (JSON.stringify(next[p]) !== JSON.stringify(trust[p])) fail(p + " entry would change");
    if (JSON.stringify(trust["pif-service"]) !== JSON.stringify(pub)) {
      const metadata = { ...cm.metadata };
      for (const f of ["resourceVersion", "uid", "creationTimestamp", "managedFields", "generation", "selfLink"])
        delete metadata[f];
      const out = { apiVersion: cm.apiVersion || "v1", kind: "ConfigMap", metadata,
        data: { ...cm.data, "trust.json": JSON.stringify(next, null, 2) } };
      if (cm.binaryData) out.binaryData = cm.binaryData;
      fs.writeFileSync(outFile, JSON.stringify(out));
    }
    console.log(thumb(pub));
  ' "$@"
}

kubectl -n "$ns" get configmap "$registry" -o json > "$work/configmap.json" \
  || { echo "ConfigMap $ns/$registry is missing" >&2; exit 1; }
# Refuse a bad registry before anything is written, the Secret included.
registry_tool check "$work/configmap.json"

if kubectl -n "$ns" get secret "$secret" >/dev/null 2>&1; then
  kubectl -n "$ns" get secret "$secret" -o jsonpath='{.data.signing\.jwk}' | base64 -d > "$work/signing.jwk"
else
  node -e '
    const { generateKeyPairSync } = require("crypto");
    const { privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
    const jwk = privateKey.export({ format: "jwk" });
    require("fs").writeFileSync(process.argv[1], JSON.stringify({ kty: jwk.kty, crv: jwk.crv, x: jwk.x, y: jwk.y, d: jwk.d }));
  ' "$work/signing.jwk"
  kubectl -n "$ns" create secret generic "$secret" --from-file=signing.jwk="$work/signing.jwk" >/dev/null
fi

registry_tool build "$work/configmap.json" "$work/signing.jwk" "$work/next.json"
rm -f "$work/signing.jwk"
if [ -s "$work/next.json" ]; then
  kubectl -n "$ns" apply -f - < "$work/next.json" >/dev/null
fi
