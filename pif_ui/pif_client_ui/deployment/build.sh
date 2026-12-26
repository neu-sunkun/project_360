#!/usr/bin/env bash
# Builds dist/ for the image: npm ci, npm run build (strict TypeScript, then Vite) and the Playwright journey
# (npm run e2e), as AGENTS.md requires, then copies dist/ back here for the Dockerfile, which only copies it.
# deployment/dev-deploy.json lists this as the image's "build" step. Run bash deployment/build.sh from
# pif_ui/pif_client_ui before building the image.
#
# Everything runs in a throwaway container of the Playwright image, which has Node and the browsers, so the host needs
# only Docker. Keep its version equal to @playwright/test in package-lock.json. Sources go in without node_modules,
# dist, .env files or local material.
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: keep container paths as written

IMAGE="${PLAYWRIGHT_IMAGE:-mcr.microsoft.com/playwright:v1.65.1-noble}"
container="$(docker create -i "$IMAGE" bash -c 'set -e; mkdir -p /build && tar -x -C /build && cd /build &&
  npm ci --no-audit --no-fund && npm run build && npm run e2e -- --reporter=line')"
trap 'docker rm -f "$container" >/dev/null 2>&1 || true' EXIT
echo "build.sh: npm ci, build and e2e in $IMAGE"
tar -c --exclude=./node_modules --exclude=./dist --exclude=./.local --exclude='.env*' --exclude=./test-results \
  --exclude=./playwright-report --exclude=./deployment . | docker start -a -i "$container"
rm -rf dist
docker cp "$container:/build/dist" dist
[[ -f dist/index.html ]] || { echo "build.sh: the build wrote no dist/index.html" >&2; exit 1; }
echo "build.sh: wrote dist/"
