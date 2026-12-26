#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

args=(workbench-api deployment/chart -n dev -f deployment/dev.yaml
  --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid)
helm template "${args[@]}" >/dev/null

reject_client() {
  local service=$1 audience=$2 scope=$3 expected=$4 output
  shift 4
  if output=$(helm template "${args[@]}" "$@" --set-json \
      "serviceAuth.clients={\"system:serviceaccount:dev:fixture\":{\"service\":\"$service\",\"grants\":{\"$audience\":[\"$scope\"]}}}" 2>&1); then
    echo "Rendered a client with service $service and scope $scope" >&2
    return 1
  fi
  if [[ $output != *"$expected"* ]]; then
    echo "$output" >&2
    return 1
  fi
}

reject_client workbench-api notification notification.templates.read 'reserved service workbench-api'
reject_client fixture notification notification.gateway 'reserved scope notification.gateway'
reject_client fixture notification notification.send 'reserved scope notification.send'
reject_client fixture reports notification.read 'reserved scope notification.read'
reject_client workbench-api notification notification.templates.read 'reserved service workbench-api' \
  --set serviceAuth.enabled=false --set serviceAuth.transport=tls
echo 'Service auth registry checks passed.'
