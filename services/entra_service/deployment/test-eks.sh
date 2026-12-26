#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d);trap 'rm -rf -- "$scratch"' EXIT
fixtureRoot=$scratch
source deployment/entra.sh
die(){ echo "error: $*" >&2; exit 1; }
NAMESPACE=dev DB_ADMIN_SECRET=rds-admin
kubectl=(fixture_kubectl)
tenant=10000000-0000-0000-0000-000000000001
client=20000000-0000-0000-0000-000000000001
jq -n --arg t "$tenant" --arg c "$client" '{spec:{template:{spec:{containers:[{env:[{name:"ENTRA_TENANT_ID",value:$t},{name:"ENTRA_CLIENT_ID",value:$c},{name:"ENTRA_API_SCOPE",value:("api://"+$c+"/access")},{name:"CORS_ORIGIN",value:"https://workbench.example"}]}]}}}}' >"$scratch/gateway"
jq -n --arg t "$tenant" --arg c "$client" '{metadata:{resourceVersion:"1"},data:{"tenant-id":($t|@base64),"client-id":($c|@base64),"client.secret":("synthetic-oauth-credential-123456"|@base64)}}' >"$scratch/oauth"
fixture_kubectl(){
  case "$1:$2:${3:-}" in
    get:deployment:workbench-api) cat "$fixtureRoot/gateway";;
    get:secret:shared-entra-oauth) if [[ ${NO_SEED:-false} != true ]];then cat "$fixtureRoot/oauth";fi;;
    get:secret:existing-entra) cat "$fixtureRoot/existing-oauth";;
    get:secret:shared-entra-credentials) [[ ! -f $fixtureRoot/runtime ]] || cat "$fixtureRoot/runtime";;
    get:secret:rds-admin) echo '{"data":{"username":"cG9zdGdyZXM="}}';;
    create:-f:*) cp "$3" "$fixtureRoot/runtime";;
    *) return 1;;
  esac
}
set_args=();configure_entra
before=$(sha256sum "$scratch/runtime")
set_args=();configure_entra
[[ $before == "$(sha256sum "$scratch/runtime")" ]]
args=(shared-entra deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set image.tag=fixture --set database.host=fixture.invalid "${set_args[@]}" >/dev/null
helm template "${args[@]}" "${set_args[@]}" >"$scratch/rendered"
python3 - "$scratch/rendered" <<'PY'
import json,sys,yaml
docs=list(yaml.safe_load_all(open(sys.argv[1])))
config=next(x for x in docs if x['kind']=='ConfigMap' and x['metadata']['name']=='shared-entra-config')['data']
assert config['ENTRA_SYNC_ENABLED']=='true' and config['ENTRA_SYNC_INTERVAL_SECONDS']=='300' and config['ENTRA_WEBHOOK_ENABLED']=='false'
app=json.loads(next(x for x in docs if x['metadata']['name']=='shared-entra-config-applications')['data']['applications.json'])[0]
assert app['publicBaseUrl']=='https://workbench.example' and app['secureCookie'] and app['idleMinutes']==30 and app['absoluteHours']==10
pod=next(x for x in docs if x['kind']=='Deployment')['spec']['template']['spec']
assert not any(v.get('secret',{}).get('secretName')=='rds-admin' for v in pod['volumes'])
assert any(v.get('secret',{}).get('secretName')=='shared-entra-oauth' for v in pod['volumes'])
assert any(e.get('valueFrom',{}).get('secretKeyRef',{}).get('name')=='workbench-api-redis' for e in pod['containers'][0]['env'])
job=next(x for x in docs if x['kind']=='Job')
assert job['metadata']['annotations']['helm.sh/hook']=='pre-install,pre-upgrade'
assert job['spec']['template']['spec']['serviceAccountName']=='shared-entra-migrate'
assert 'rds-admin' not in open(sys.argv[1]).read()
assert 'sync-db.password' not in open(sys.argv[1]).read()
assert config['ENTRA_SYNC_DB_USERNAME']=='dev_entra_access_role'
assert 'synthetic-oauth-credential' not in open(sys.argv[1]).read()
PY
# UAT uses EKS Pod Identity: the platform owns the one account, which the Deployment and database Job share.
helm template shared-entra deployment/chart -n uat -f deployment/uat.yaml --set registry=fixture.invalid --set image.tag=fixture \
  --set database.host=fixture.invalid --set application.publicBaseUrl=https://workbench.example >"$scratch/uat"
python3 - "$scratch/rendered" "$scratch/uat" <<'PY'
import sys,yaml
def load(path): return [x for x in yaml.safe_load_all(open(path)) if x]
def pods(docs): return {x['kind']:x['spec']['template']['spec'] for x in docs if x['kind'] in ('Deployment','Job')}
dev,uat=load(sys.argv[1]),load(sys.argv[2])
accounts={x['metadata']['name']:x for x in dev if x['kind']=='ServiceAccount'}
assert set(accounts)=={'shared-entra','shared-entra-migrate'}
assert all(x['metadata']['annotations']['eks.amazonaws.com/role-arn'] and x['automountServiceAccountToken'] is True for x in accounts.values())
assert {k:p['serviceAccountName'] for k,p in pods(dev).items()}=={'Deployment':'shared-entra','Job':'shared-entra-migrate'}
assert not any(x['kind']=='ServiceAccount' for x in uat) and 'eks.amazonaws.com/role-arn' not in open(sys.argv[2]).read()
assert {p['serviceAccountName'] for p in pods(uat).values()}=={'uobkh-sg-uat-360portal-entra-access-app'} and len(pods(uat))==2
assert all(p['automountServiceAccountToken'] is True for docs in (dev,uat) for p in pods(docs).values())
PY
cp "$scratch/gateway" "$scratch/base-gateway"
jq '.data.LOGIN_SECRET=.data["client.secret"] | .data.ENTRA_CLIENT_SECRET=.data["client.secret"]' "$scratch/oauth" >"$scratch/existing-oauth"
NO_SEED=true
for mechanism in direct file subpath envfrom;do
  case "$mechanism" in
    direct) jq '.spec.template.spec.containers[0].env += [{name:"ENTRA_CLIENT_SECRET",valueFrom:{secretKeyRef:{name:"existing-entra",key:"LOGIN_SECRET"}}}]' "$scratch/base-gateway" >"$scratch/gateway";;
    file) jq '.spec.template.spec.containers[0].env += [{name:"ENTRA_CLIENT_SECRET_FILE",value:"/run/existing/login.key"}] | .spec.template.spec.containers[0].volumeMounts=[{name:"old-oauth",mountPath:"/run/existing"}] | .spec.template.spec.volumes=[{name:"old-oauth",secret:{secretName:"existing-entra",items:[{key:"LOGIN_SECRET",path:"login.key"}]}}]' "$scratch/base-gateway" >"$scratch/gateway";;
    subpath) jq '.spec.template.spec.containers[0].env += [{name:"ENTRA_CLIENT_SECRET_FILE",value:"/run/existing/login.key"}] | .spec.template.spec.containers[0].volumeMounts=[{name:"old-oauth",mountPath:"/run/existing/login.key",subPath:"login.key"}] | .spec.template.spec.volumes=[{name:"old-oauth",secret:{secretName:"existing-entra",items:[{key:"LOGIN_SECRET",path:"login.key"}]}}]' "$scratch/base-gateway" >"$scratch/gateway";;
    envfrom) jq '.spec.template.spec.containers[0].envFrom=[{secretRef:{name:"existing-entra"}}]' "$scratch/base-gateway" >"$scratch/gateway";;
  esac
  reference=$(resolve_entra_oauth "$(cat "$scratch/gateway")" "$tenant" "$client")
  [[ $(jq -r .name <<<"$reference") == existing-entra ]]
  if [[ $mechanism == direct ]];then
    set_args=();configure_entra
    helm template "${args[@]}" "${set_args[@]}" >"$scratch/reused"
    grep -Fq 'secretName: existing-entra' "$scratch/reused"
    grep -Fq 'key: "LOGIN_SECRET", path: client.secret' "$scratch/reused"
  fi
done
# Unknown credential absence is not proof that the public SPA identifiers are a secret.
if (resolve_entra_oauth "$(cat "$scratch/base-gateway")" "$tenant" "$client") >"$scratch/error" 2>&1;then echo 'Accepted missing server-side credential' >&2;exit 1;fi
! grep -q 'synthetic-oauth-credential' "$scratch/error"
NO_SEED=false
cp "$scratch/base-gateway" "$scratch/gateway"
cp "$scratch/oauth" "$scratch/good-oauth"
jq '.data["client-id"]=("wrong-client"|@base64)' "$scratch/oauth" >"$scratch/bad";mv "$scratch/bad" "$scratch/oauth"
if (configure_entra) >"$scratch/error" 2>&1;then echo 'Accepted mismatched OAuth application' >&2;exit 1;fi
! grep -q 'synthetic-oauth-credential' "$scratch/error"
cp "$scratch/good-oauth" "$scratch/oauth"
cp "$scratch/runtime" "$scratch/good-runtime"
jq '.data["token-encryption.key"]="YmFk"' "$scratch/runtime" >"$scratch/bad";mv "$scratch/bad" "$scratch/runtime"
before=$(sha256sum "$scratch/runtime")
if (ensure_entra_runtime_secret) >"$scratch/error" 2>&1;then echo 'Accepted invalid retained encryption key' >&2;exit 1;fi
[[ $before == "$(sha256sum "$scratch/runtime")" ]]
cp "$scratch/good-runtime" "$scratch/runtime"
curl(){
  local out='' item;while (($#));do item=$1;shift;case "$item" in -o) out=$1;shift;;esac;done
  [[ $out == /dev/null ]] || jq -n --arg state "${FAKE_STATUS:-SUCCEEDED}" --arg stamp "$(date -u +%Y-%m-%dT%H:%M:%SZ)" '{last_run_status:$state,last_successful_sync_at:$stamp}' >"$out"
}
sleep(){ :; }
verify_entra_sync
if (FAKE_STATUS=FAILED verify_entra_sync) >"$scratch/error" 2>&1;then echo 'Accepted failed Graph publication' >&2;exit 1;fi
echo 'PASS EKS derives existing settings, preserves keys, isolates owner credentials, renders sync/login config and gates publication'
