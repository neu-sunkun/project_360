#!/usr/bin/env bash
# Builds TR/dist and EAM/dist for the two images: npm ci at the workspace root, the portal tests (shared Vitest suite
# and TR's node tests, as AGENTS.md lists them), then npm run build:tr and build:eam (strict TypeScript, then Vite).
# The Dockerfiles only copy dist/. deployment/dev-deploy.json lists this as both images' "build" step.
# Run bash deployment/build.sh once from pif_ui/pif_tr_eam_ui before building both images.
#
# Everything runs in a throwaway container of NODE_IMAGE, so the host needs only Docker. Sources go in without
# node_modules, dist, .env files or local material.
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: keep container paths as written

NODE_IMAGE="${NODE_IMAGE:-node:26.13.0-alpine}"
container="$(docker create -i "$NODE_IMAGE" sh -c 'set -e; mkdir -p /build && tar -x -C /build && cd /build &&
  npm ci --no-audit --no-fund &&
  npm exec --workspace shared -- vitest run --config ../vitest.config.ts &&
  npm test --workspace TR &&
  npm run build:tr && npm run build:eam')"
trap 'docker rm -f "$container" >/dev/null 2>&1 || true' EXIT
echo "build.sh: npm ci, tests, build:tr and build:eam in $NODE_IMAGE"
tar -c --exclude=node_modules --exclude=dist --exclude=.local --exclude='.env*' --exclude=test-results \
  --exclude=playwright-report -- package.json package-lock.json vitest.config.ts shared TR EAM |
  docker start -a -i "$container"
for app in TR EAM; do
  rm -rf "$app/dist"
  docker cp "$container:/build/$app/dist" "$app/dist"
  [[ -f $app/dist/index.html ]] || { echo "build.sh: the build wrote no $app/dist/index.html" >&2; exit 1; }
done
echo "build.sh: wrote TR/dist and EAM/dist"
