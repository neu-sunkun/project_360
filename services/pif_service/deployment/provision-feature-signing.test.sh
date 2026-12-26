#!/usr/bin/env bash
# Tests provision-feature-signing.sh against a fake kubectl on PATH (no cluster): first run, rerun, a registry that
# already lists pif-service, and refused inputs that must change nothing. Keys are generated per run; nothing leaves
# the temporary directory.
#
#   deployment/provision-feature-signing.test.sh
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
script="$here/provision-feature-signing.sh"
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
failures=0

# The fake cluster: one Secret (signing.jwk, base64 as kubectl prints it) and one ConfigMap (its full JSON object).
mkdir -p "$root/bin"
cat > "$root/bin/kubectl" <<'FAKE'
#!/usr/bin/env bash
set -euo pipefail
state="$FAKE_STATE"
echo "$*" >> "$state/calls"
[ "$1" = "-n" ] && [ "$2" = "dev" ] || { echo "fake kubectl: unexpected namespace: $*" >&2; exit 2; }
shift 2
case "$*" in
  "get secret pif-service-feature-signing")
    [ -f "$state/secret" ] ;;
  "get secret pif-service-feature-signing -o jsonpath={.data.signing\\.jwk}")
    [ -f "$state/secret" ] && cat "$state/secret" ;;
  "create secret generic pif-service-feature-signing --from-file=signing.jwk="*)
    [ ! -f "$state/secret" ] || { echo "already exists" >&2; exit 1; }
    last="${@: -1}"; base64 -w0 < "${last#--from-file=signing.jwk=}" > "$state/secret" ;;
  "get configmap workbench-feature-trust -o json")
    [ -f "$state/configmap.json" ] && cat "$state/configmap.json" ;;
  "apply -f -")
    cat > "$state/configmap.json"; echo applied >> "$state/applies" ;;
  *) echo "fake kubectl: unexpected command: $*" >&2; exit 2 ;;
esac
FAKE
chmod +x "$root/bin/kubectl"

# Node helpers: P-256 keys, a ConfigMap around a trust document, and assertions over the fake cluster.
helper="$root/helper.js"
cat > "$helper" <<'JS'
const fs = require("fs"), crypto = require("crypto");
const [command, ...args] = process.argv.slice(2);
const key = () => {
  const jwk = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey.export({ format: "jwk" });
  return { kty: jwk.kty, crv: jwk.crv, x: jwk.x, y: jwk.y, d: jwk.d };
};
const pub = k => ({ kty: k.kty, crv: k.crv, x: k.x, y: k.y });
const thumb = k => crypto.createHash("sha256")
  .update(JSON.stringify({ crv: k.crv, kty: k.kty, x: k.x, y: k.y })).digest("base64url");
const peers = ["gateway", "client360", "mastersearch", "inhousesystems", "export"];
const read = f => JSON.parse(fs.readFileSync(f, "utf8"));
const fail = m => { console.error(m); process.exit(1); };
if (command === "configmap") {            // configmap <out> <names,...> [private-entry]
  const trust = {};
  for (const name of args[1].split(",")) trust[name] = args[2] === name ? key() : pub(key());
  fs.writeFileSync(args[0], JSON.stringify({
    apiVersion: "v1", kind: "ConfigMap",
    metadata: { name: "workbench-feature-trust", namespace: "dev", labels: { team: "platform" },
      annotations: { "example.com/owner": "operators" }, resourceVersion: "41", uid: "u-1",
      creationTimestamp: "2026-11-01T00:00:00Z", managedFields: [{ manager: "kubectl" }] },
    data: { "trust.json": JSON.stringify(trust, null, 2), "README.txt": "public keys only\n" } }));
} else if (command === "duplicate") {      // duplicate <configmap>: export reuses client360's key
  const cm = read(args[0]), trust = JSON.parse(cm.data["trust.json"]);
  trust.export = trust.client360; cm.data["trust.json"] = JSON.stringify(trust);
  fs.writeFileSync(args[0], JSON.stringify(cm));
} else if (command === "secret") {         // secret <out>: base64 private JWK, as the fake stores it
  fs.writeFileSync(args[0], Buffer.from(JSON.stringify(key())).toString("base64"));
} else if (command === "stale") {          // stale <configmap>: add a pif-service entry that is not the Secret's
  const cm = read(args[0]), trust = JSON.parse(cm.data["trust.json"]);
  trust["pif-service"] = pub(key()); cm.data["trust.json"] = JSON.stringify(trust);
  fs.writeFileSync(args[0], JSON.stringify(cm));
} else if (command === "check") {          // check <before.json> <after.json> <secret> <stdout>
  const before = read(args[0]), after = read(args[1]);
  const signing = JSON.parse(Buffer.from(fs.readFileSync(args[2], "utf8"), "base64").toString("utf8"));
  const out = fs.readFileSync(args[3], "utf8");
  const was = JSON.parse(before.data["trust.json"]), now = JSON.parse(after.data["trust.json"]);
  const names = Object.keys(now);
  if (JSON.stringify([...names].sort()) !== JSON.stringify([...peers, "pif-service"].sort())) fail("keys " + names);
  for (const p of peers) if (JSON.stringify(now[p]) !== JSON.stringify(was[p])) fail(p + " entry changed");
  if (JSON.stringify(now["pif-service"]) !== JSON.stringify(pub(signing))) fail("pif-service is not the Secret's public key");
  if (Object.values(now).some(k => "d" in k)) fail("a private key reached the registry");
  if (after.data["README.txt"] !== before.data["README.txt"]) fail("other data key changed");
  if (Object.keys(after.data).length !== 2) fail("data keys " + Object.keys(after.data));
  if (JSON.stringify(after.metadata.labels) !== JSON.stringify(before.metadata.labels)) fail("labels changed");
  if (JSON.stringify(after.metadata.annotations) !== JSON.stringify(before.metadata.annotations)) fail("annotations changed");
  if (after.metadata.name !== "workbench-feature-trust" || after.metadata.namespace !== "dev") fail("wrong object");
  for (const f of ["resourceVersion", "uid", "creationTimestamp", "managedFields"])
    if (f in after.metadata) fail("server field " + f + " was applied");
  if (out !== thumb(signing) + "\n") fail("stdout is not exactly the pif-service thumbprint: " + JSON.stringify(out));
  if (out.includes(signing.d)) fail("private key printed");
}
JS

run() {  # run <case>: fresh fake cluster in $root/<case>; sets $state, $status
  state="$root/$1"
  mkdir -p "$state"
  status=0
  FAKE_STATE="$state" PATH="$root/bin:$PATH" bash "$script" dev > "$state/stdout" 2> "$state/stderr" || status=$?
}
again() {  # again: rerun against the same fake cluster
  status=0
  FAKE_STATE="$state" PATH="$root/bin:$PATH" bash "$script" dev > "$state/stdout" 2> "$state/stderr" || status=$?
}
expect() {  # expect <description> <command...>
  local what=$1; shift
  if "$@"; then echo "ok   $what"; else echo "FAIL $what"; failures=$((failures + 1)); [ -n "${state:-}" ] && sed 's/^/     /' "$state/stderr" >&2 || true; fi
}
applies() { [ -f "$state/applies" ] && wc -l < "$state/applies" | tr -d ' ' || echo 0; }

five=gateway,client360,mastersearch,inhousesystems,export

# 1. First run: creates the Secret, adds pif-service to the five-entry registry, keeps everything else.
state="$root/first"; mkdir -p "$state"
node "$helper" configmap "$state/configmap.json" "$five"
cp "$state/configmap.json" "$state/before.json"
run first
expect "first run succeeds" test "$status" -eq 0
expect "first run creates the Secret" test -s "$state/secret"
expect "first run applies once" test "$(applies)" = 1
expect "first run: six entries, five unchanged, metadata kept, prints only the thumbprint" \
  node "$helper" check "$state/before.json" "$state/configmap.json" "$state/secret" "$state/stdout"

# 2. Rerun: the Secret is kept and the registry already matches, so nothing is written.
cp "$state/secret" "$state/secret.before"; cp "$state/configmap.json" "$state/after-first.json"
again
expect "rerun succeeds" test "$status" -eq 0
expect "rerun keeps the Secret" cmp -s "$state/secret" "$state/secret.before"
expect "rerun applies nothing" test "$(applies)" = 1
expect "rerun leaves the registry as it was" cmp -s "$state/configmap.json" "$state/after-first.json"
expect "rerun prints only the same thumbprint" \
  node "$helper" check "$state/before.json" "$state/configmap.json" "$state/secret" "$state/stdout"
expect "only the first run created a Secret" test "$(grep -c '^-n dev create secret' "$state/calls")" = 1

# 3. Six-entry input whose pif-service key is stale: replaced by the existing Secret's key, others unchanged.
state="$root/six"; mkdir -p "$state"
node "$helper" configmap "$state/configmap.json" "$five"
node "$helper" stale "$state/configmap.json"
node "$helper" secret "$state/secret"
cp "$state/configmap.json" "$state/before.json"; cp "$state/secret" "$state/secret.before"
run six
expect "six-entry input succeeds" test "$status" -eq 0
expect "six-entry input keeps the existing Secret" cmp -s "$state/secret" "$state/secret.before"
expect "six-entry input replaces only pif-service" \
  node "$helper" check "$state/before.json" "$state/configmap.json" "$state/secret" "$state/stdout"

# 4. Refused inputs: nothing is created or applied, and nothing is printed on stdout.
refused() {  # refused <case> <names> [private-entry] [duplicate]
  state="$root/$1"; mkdir -p "$state"
  node "$helper" configmap "$state/configmap.json" "$2" "${3:-}"
  [ "${4:-}" = duplicate ] && node "$helper" duplicate "$state/configmap.json"
  cp "$state/configmap.json" "$state/before.json"
  run "$1"
  expect "$1: refused" test "$status" -ne 0
  expect "$1: no Secret created" test ! -e "$state/secret"
  expect "$1: nothing applied" test "$(applies)" = 0
  expect "$1: registry unchanged" cmp -s "$state/configmap.json" "$state/before.json"
  expect "$1: nothing on stdout" test ! -s "$state/stdout"
}
refused missing-key gateway,client360,mastersearch,inhousesystems
refused extra-key "$five,reporting"
refused private-entry "$five" mastersearch
refused duplicate-key "$five" "" duplicate
state="$root/no-configmap"; mkdir -p "$state"; run no-configmap
expect "no-configmap: refused" test "$status" -ne 0
expect "no-configmap: no Secret created" test ! -e "$state/secret"

if [ "$failures" -ne 0 ]; then echo "$failures check(s) failed"; exit 1; fi
echo "all checks passed"
