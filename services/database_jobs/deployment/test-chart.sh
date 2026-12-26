#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
for env in dev uat prod; do
  unscheduled="$(helm template db-schedules deployment/chart -f "deployment/$env.yaml")"
  if grep -q "kind: CronJob" <<<"$unscheduled"; then exit 1; fi
  scheduled="$(helm template db-schedules deployment/chart -f "deployment/$env.yaml" \
    --set scheduler.enabled=true --set scheduler.gatewayOrigin=https://workbench.example.com \
    --set registry=registry.example.com --set image.tag=fixture \
    --set-string "schedules.rws.schedule=0 11 * * *" \
    --set-string "schedules.cdb.schedule=0 12 * * *" \
    --set-string "schedules.pdpa.schedule=0 13 * * *")"
  test "$(grep -c '^kind: CronJob$' <<<"$scheduled")" -eq 4
  test "$(grep -c '^  suspend: true$' <<<"$scheduled")" -eq 4
  for job in gold rws cdb pdpa; do
    grep -q "serviceAccountName: workbench-schedule-$job" <<<"$scheduled"
    grep -q "name: PROCESSING_JOB, value: \"$job\"" <<<"$scheduled"
  done
  if grep -Eq 'secretKeyRef|DATABASE_URL|rds-db|kind: Role' <<<"$scheduled"; then exit 1; fi
  grep -q 'audience: "workbench-service-exchange"' <<<"$scheduled"
done
echo "PASS: optional scheduler, workload identity and no processing credentials"
