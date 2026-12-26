#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
args=(shared-inbox deployment/chart -f deployment/dev.yaml --set registry=example.invalid --set image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -f deployment/dev.yaml --set registry=example.invalid --set image.tag=fixture --set database.host=fixture.invalid >/dev/null
helm template "${args[@]}" >"$scratch/rendered.yaml"
for expected in 'name: shared-inbox' 'containerPort: 8083' 'path: /ready' 'runAsNonRoot: true' 'readOnlyRootFilesystem: true' 'name: shared-inbox-config' 'secretName: shared-inbox-credentials' 'key: gateway.key' 'key: broker.password'; do
  grep -Fq "$expected" "$scratch/rendered.yaml"
done
grep -q 'configMapRef: {name: shared-inbox-config}' "$scratch/rendered.yaml"
grep -q 'INBOX_RABBITMQ_HOST: "notification-rabbitmq"' "$scratch/rendered.yaml"
grep -q 'jdbc:aws-wrapper:postgresql://fixture.invalid:5432/notification_inbox?sslmode=verify-full' "$scratch/rendered.yaml"
grep -q 'eks.amazonaws.com/role-arn:' "$scratch/rendered.yaml"
if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/rendered.yaml"; then exit 1; fi
! grep -q 'secretRef:' "$scratch/rendered.yaml"
awk '/^kind: ConfigMap/{cm=1} /^---/{cm=0} cm' "$scratch/rendered.yaml" >"$scratch/config.yaml"
! grep -q 'password\|gateway.key\|broker.password' "$scratch/config.yaml"
printf '%s\n' 'PASS inbox: ordinary settings in managed ConfigMap; passwords/key remain read-only Secret mounts'
helm template "${args[@]}" --set replicas=2 >"$scratch/multiple.yaml"
grep -q 'replicas: 2' "$scratch/multiple.yaml"
grep -q 'type: RollingUpdate' "$scratch/multiple.yaml"
grep -q 'maxUnavailable: 0' "$scratch/multiple.yaml"
if helm template "${args[@]}" --set replicas=0 >"$scratch/invalid.yaml" 2>"$scratch/error"; then exit 1; fi
printf '%s\n' 'PASS multiple inbox replicas and zero-unavailable rolling updates; zero replicas rejected'
helm template "${args[@]}" --set config.INBOX_RABBITMQ_HOST=changed-broker >"$scratch/changed.yaml"
[[ $(awk '/checksum\/config:/{print $2}' "$scratch/rendered.yaml") != "$(awk '/checksum\/config:/{print $2}' "$scratch/changed.yaml")" ]]
printf '%s\n' 'PASS inbox config edits trigger a pod rollout'
for setting in config.INBOX_RABBITMQ_HOST= config.INBOX_RABBITMQ_PASSWORD=fixture_sensitive database.host=user:fixture_sensitive@fixture.invalid 'config.INBOX_DB_URL=jdbc:postgresql://user:fixture_sensitive@fixture.invalid/notification_inbox' 'config.INBOX_DB_URL=jdbc:postgresql://fixture.invalid/notification_inbox?password=fixture_sensitive'; do
  if helm template "${args[@]}" --set-string "$setting" >"$scratch/invalid.yaml" 2>"$scratch/error"; then exit 1; fi
  ! grep -q fixture_sensitive "$scratch/error"
done
printf '%s\n' 'PASS inbox missing broker settings and credentials in public config are rejected'
