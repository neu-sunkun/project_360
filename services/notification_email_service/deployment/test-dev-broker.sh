#!/usr/bin/env bash
# Checks the dev chart's broker definitions: rendering and validation with helm, then (when Docker is available)
# boots the real broker image the way the pod does, with synthetic passwords only. Run from anywhere:
#   bash services/notification_email_service/deployment/test-dev-broker.sh
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: keep "/" and container paths as written
scratch=$(mktemp -d)
broker=
trap '[[ -z $broker ]] || docker rm -f "$broker" >/dev/null 2>&1; rm -rf -- "$scratch"' EXIT
sets=(--set registry=123456789012.dkr.ecr.ap-southeast-1.amazonaws.com --set notification.image.tag=fixture
  --set database.host=fixture.invalid)
args=(notification deployment/chart -n dev -f deployment/dev.yaml "${sets[@]}")

helm lint deployment/chart -f deployment/dev.yaml "${sets[@]}" >/dev/null
helm template "${args[@]}" --show-only templates/dependencies.yaml >"$scratch/rendered.yaml"
for expected in 'load_definitions = /etc/rabbitmq/definitions' 'emptyDir: { sizeLimit: 1Mi }' \
  'secretName: notification-dev-credentials' 'secretName: shared-inbox-credentials' 'key: "broker.password", path: password' \
  'optional: true' 'user-inbox-service.json: |' 'add_user inbox-service' 'checksum/extra-users:'; do
  grep -Fq "$expected" "$scratch/rendered.yaml" || { echo "FAIL missing: $expected" >&2; exit 1; }
done
! grep -q '"password"' "$scratch/rendered.yaml"
printf '%s\n' 'PASS chart: base Secret plus inbox-service from shared-inbox-credentials (optional); no plaintext field'

helm template "${args[@]}" --set rabbitmq.extraUsers=null --show-only templates/dependencies.yaml >"$scratch/none.yaml"
! grep -q 'extra-users/' "$scratch/none.yaml"
for bad in 'rabbitmq.extraUsers[0].name=Bad_User' 'rabbitmq.extraUsers[0].secretName=' 'rabbitmq.extraUsers[0].read='; do
  if helm template "${args[@]}" --set-string "$bad" >/dev/null 2>&1; then echo "FAIL accepted $bad" >&2; exit 1; fi
done
printf '%s\n' 'PASS chart: renders without extra users; rejects bad names, missing Secrets and missing grants'

if ! docker info >/dev/null 2>&1; then echo 'SKIP broker boot: Docker is not available'; exit 0; fi
image=rabbitmq:4.1-management-alpine
hostpath() { if command -v cygpath >/dev/null; then cygpath -w "$1"; else printf '%s' "$1"; fi; }
# One ConfigMap key from the render: a block scalar indented four spaces under data.
config_key() { awk -v key="  $1: |" '$0==key{on=1;next} on&&$0!~/^    /{on=0} on{sub(/^    /,"");print}' "$scratch/rendered.yaml"; }

boot() {  # $1 = scenario directory; its extra/ holds the inbox password file, if any
  local dir=$scratch/$1
  mkdir -p "$dir/config" "$dir/base" "$dir/definitions" "$dir/extra"
  config_key assemble-definitions.sh >"$dir/config/assemble-definitions.sh"
  config_key user-inbox-service.json >"$dir/config/user-inbox-service.json"
  config_key 20-definitions.conf >"$dir/20-definitions.conf"
  cp rabbitmq/definitions.json "$dir/base/definitions.json"   # local-only users, in the dev Secret's shape
  chmod -R a+rwX "$dir"
  # The init container, as in the pod: non-root, read-only root filesystem.
  docker run --rm --read-only --user 100:101 \
    -v "$(hostpath "$dir/config"):/etc/rabbitmq/config:ro" \
    -v "$(hostpath "$dir/base"):/etc/rabbitmq/base-definitions:ro" \
    -v "$(hostpath "$dir/definitions"):/etc/rabbitmq/definitions" \
    -v "$(hostpath "$dir/extra"):/etc/rabbitmq/extra-users/inbox-service:ro" \
    --entrypoint sh "$image" /etc/rabbitmq/config/assemble-definitions.sh >"$dir/init.log" 2>&1
  broker=$(docker run -d -v "$(hostpath "$dir/definitions"):/etc/rabbitmq/definitions:ro" \
    -v "$(hostpath "$dir/20-definitions.conf"):/etc/rabbitmq/conf.d/20-definitions.conf:ro" "$image")
  for _ in $(seq 1 60); do
    docker exec --user rabbitmq "$broker" rabbitmq-diagnostics -q check_port_connectivity >/dev/null 2>&1 && break
    [[ $(docker inspect -f '{{.State.Running}}' "$broker") == true ]] || break
    sleep 2
  done
  docker exec --user rabbitmq "$broker" rabbitmqctl -q list_users >"$dir/users.txt" || { docker logs "$broker" 2>&1 | tail -20 >&2; exit 1; }
  docker exec --user rabbitmq "$broker" rabbitmqctl -q list_permissions -p / --formatter json >"$dir/permissions.json"
}
login() { docker exec --user rabbitmq "$broker" rabbitmqctl -q authenticate_user "$1" "$2" >/dev/null 2>&1; }
stop() { docker rm -f "$broker" >/dev/null; broker=; }

inbox=$(head -c 24 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n')
mkdir -p "$scratch/present/extra"
printf ' %s \n' "$inbox" >"$scratch/present/extra/password"   # surrounding whitespace, trimmed like the inbox does
boot present
grep -q 'inbox-service: added' "$scratch/present/init.log"
! grep -rq -- "$inbox" "$scratch/present/init.log" "$scratch/present/definitions"
for user in admin notification-service pif-service workflow-service inbox-service; do
  grep -q "^$user[[:space:]]" "$scratch/present/users.txt" || { echo "FAIL user $user missing" >&2; exit 1; }
done
! grep -q '^guest' "$scratch/present/users.txt"
grep -Fq '{"user":"inbox-service","configure":"^workbench-inbox(\\..*)?$","write":"^workbench-inbox(\\..*)?$","read":"^workbench-inbox(\\..*)?$"}' \
  "$scratch/present/permissions.json"
grep -Fq '{"user":"workflow-service","configure":"^$","write":"^notification$","read":"^$"}' "$scratch/present/permissions.json"
login inbox-service "$inbox"
login notification-service notification_local_only
! login inbox-service "wrong-$inbox"
stop
printf '%s\n' 'PASS broker: base users and grants kept; inbox-service logs in with its Secret password; no guest; nothing logged'

boot absent
grep -q 'WARNING: broker user inbox-service not created' "$scratch/absent/init.log"
! grep -q '^inbox-service' "$scratch/absent/users.txt"
login notification-service notification_local_only
stop
printf '%s\n' 'PASS broker: a missing inbox password skips only that user; the broker and base users still start'
