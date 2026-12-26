#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
args=(notification deployment/chart -f deployment/dev.yaml --set registry=123456789012.dkr.ecr.ap-southeast-1.amazonaws.com --set notification.image.tag=fixture --set rabbitmq.image.tag=fixture --set mailpit.image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart "${args[@]:2}" >/dev/null
helm template "${args[@]}" >"$scratch/rendered.yaml"
node -e '
  const secrets = require("./deployment/dev-deploy.json").secrets;
  if (secrets.some(s => s.requiredKeys.includes("DB_PASSWORD"))) process.exit(1);
'
# Both the serving container and pre-release migration gate must target the same DB.
[[ $(grep -Fc 'jdbc:aws-wrapper:postgresql://fixture.invalid:5432/notification_email?sslmode=verify-full' "$scratch/rendered.yaml") == 2 ]]
! grep -q '/notification?sslmode=' "$scratch/rendered.yaml"
grep -q 'kind: Job' "$scratch/rendered.yaml"
grep -q 'eks.amazonaws.com/role-arn:' "$scratch/rendered.yaml"
if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/rendered.yaml"; then exit 1; fi
helm template "${args[@]}" --show-only templates/migrate.yaml >"$scratch/job.yaml"
helm template "${args[@]}" --show-only templates/notification.yaml >"$scratch/service.yaml"
for part in job service; do
  grep -A1 'name: DB_USERNAME' "$scratch/$part.yaml" | grep -q 'value: "dev_notification_email_role"'
done
grep -q 'NOTIFICATION_RUNTIME_ROLE, value: "dev_notification"' "$scratch/job.yaml"
grep -q 'DATABASE_SESSION_ROLE, value: "dev_notification"' "$scratch/service.yaml"
if grep -q DATABASE_SESSION_ROLE "$scratch/job.yaml"; then exit 1; fi
for setting in 'database.host=user:fixture_sensitive@fixture.invalid' 'database.name=notification_email?password=fixture_sensitive'; do
  if helm template "${args[@]}" --set-string "$setting" >"$scratch/invalid" 2>"$scratch/error"; then exit 1; fi
  ! grep -q fixture_sensitive "$scratch/error"
done
printf '%s\n' 'PASS email migration and runtime use IAM with separate privileges'
