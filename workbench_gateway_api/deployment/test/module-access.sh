#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d);trap 'rm -rf -- "$scratch"' EXIT
args=(workbench-api deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid >/dev/null
helm template "${args[@]}" >"$scratch/rendered.yaml"
python3 - "$scratch/rendered.yaml" <<'PY'
import sys,yaml
docs=list(yaml.safe_load_all(open(sys.argv[1])))
job=next(x for x in docs if x and x.get('kind')=='Job' and x['metadata']['name']=='workbench-module-access')
assert job['metadata']['annotations']['helm.sh/hook']=='pre-install,pre-upgrade'
pod=job['spec']['template']['spec'];c=pod['containers'][0]
assert c['args']==['--migrate-module-access']
assert c['securityContext']['readOnlyRootFilesystem'] and pod['automountServiceAccountToken'] is True
assert pod['serviceAccountName']=='workbench-api-migrate'
assert not any(v.get('secret',{}).get('secretName')=='rds-admin' for v in pod['volumes'])
assert any(e['name']=='DATABASE_AUTH' and e['value']=='iam' for e in c['env'])
assert 'sslmode=verify-full' in next(e['value'] for e in c['env'] if e['name']=='MODULE_ACCESS_JDBC_URL')
api=next(x for x in docs if x and x.get('kind')=='Deployment' and x['metadata']['name']=='workbench-api')['spec']['template']['spec']
assert c['image']==api['containers'][0]['image']
assert not any(v.get('secret',{}).get('secretName')=='rds-admin' for v in api['volumes'])
print('PASS module access Helm: owner-only migration Job, serving credential isolation, same image and verified database TLS')
PY
helm template "${args[@]}" --set moduleAccess.migrate=false >"$scratch/disabled.yaml"
! grep -q 'name: workbench-module-access' "$scratch/disabled.yaml"
