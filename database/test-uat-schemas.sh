#!/usr/bin/env bash
# All environments follow the RDS accounts and schemas table: each service connects to its own database and,
# where the table names one, its own schema (the JDBC currentSchema).
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }
fixtures=(--set registry=123456789012.dkr.ecr.ap-southeast-1.amazonaws.com --set database.host=db.example.invalid)
render() { # render <chart dir> <env>
  local tags; tags=$(node -e 'console.log((require(process.argv[1]).images||[]).map(i=>"--set "+i.tagValue+"=fixture").join(" "))' "$PWD/$1/deployment/dev-deploy.json")
  # shellcheck disable=SC2086
  helm template x "$1/deployment/chart" -n "$2" -f "$1/deployment/$2.yaml" "${fixtures[@]}" $tags >"$scratch/out.yaml" \
    || fail "$1 [$2] does not render"
}
expect() { grep -qF -- "$1" "$scratch/out.yaml" || fail "$2: expected $1"; }

email=services/notification_email_service inbox=services/notification_inbox_service
export_=services/export_service mastersearch=services/mastersearch_service
# A pool-level schema overrides the currentSchema in the JDBC URL.
if grep -Eq '^[[:space:]]*schema:[[:space:]]*public' "$inbox/src/main/resources/application.yml"; then
  fail "Inbox forces the public schema on pooled connections"
fi
for env in dev uat prod; do
  render $email $env;        expect "jdbc:aws-wrapper:postgresql://db.example.invalid:5432/notification_email?" "email [$env]"
  render $inbox $env;        expect "/notification_inbox?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem&currentSchema=notification_inbox" "inbox [$env]"
  render $export_ $env;      expect "@db.example.invalid:5432/exports?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem&currentSchema=exports" "export [$env]"
  render $mastersearch $env; expect "@db.example.invalid:5432/mastersearch?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem&currentSchema=mastersearch" "mastersearch [$env]"
done
printf '%s\n' 'PASS dev, uat and prod: email, inbox, export and mastersearch use the table'"'"'s databases and schemas'

for bad in 'x;drop' 'Bad' 'a b'; do
  if helm template x $export_/deployment/chart -f $export_/deployment/uat.yaml "${fixtures[@]}" --set image.tag=fixture \
    --set-string database.schema="$bad" >/dev/null 2>&1; then fail "export accepts schema '$bad'"; fi
done
printf '%s\n' 'PASS invalid schema names are refused'
