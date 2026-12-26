#!/usr/bin/env bash
# Builds one package's static bundle for the deploy-only images in this folder, which copy the result instead of
# running npm themselves. Run the image's "build" command from deployment/dev-deploy.json in workbench_appshell
# before `docker build`.
#
#   bash deployment/docker/build-dist.sh [--src PATH]... --dir DIR --out DIR NPM_SCRIPT...
#
#   --src PATH   a folder or file the build needs (repeatable; default: the --dir folder). Copied into the container
#                without node_modules, dist or .env files, so local settings never reach a bundle.
#   --dir DIR    the folder where `npm ci` and then `npm run NPM_SCRIPT` (each, in order) run.
#   --out DIR    the build output, copied back to the same path here, replacing what was there.
#
# The build runs in a throwaway container of NODE_IMAGE (default: the repository's pinned Node toolchain), so the CI
# host needs only Docker. VITE_* variables set in the environment are passed to the build: they are compiled into the
# bundle. With VITE_AUTH_PROVIDER=entra and no auth bypass, the four VITE_ENTRA_* settings are required, because a
# bundle built without them cannot sign in.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: keep container paths as written

NODE_IMAGE="${NODE_IMAGE:-node:26.13.0-alpine}"
die() { echo "build-dist: $*" >&2; exit 1; }

sources=() dir="" out=""
while (( $# )); do
  case "$1" in
    --src) sources+=("${2:?--src needs a path}"); shift 2 ;;
    --dir) dir="${2:?--dir needs a folder}"; shift 2 ;;
    --out) out="${2:?--out needs a folder}"; shift 2 ;;
    --) shift; break ;;
    -*) die "unknown option $1" ;;
    *) break ;;
  esac
done
scripts=("$@")
[[ -n $dir && -n $out ]] || die "--dir and --out are required"
(( ${#scripts[@]} )) || die "name at least one npm script to run"
(( ${#sources[@]} )) || sources=("$dir")
for path in "${sources[@]}" "$dir" "$out"; do
  [[ $path != /* && $path != *..* ]] || die "$path: use a path inside the repository"
done
for path in "${sources[@]}"; do [[ -e $path ]] || die "$path does not exist"; done
for script in "${scripts[@]}"; do [[ $script =~ ^[A-Za-z0-9:_-]+$ ]] || die "invalid npm script name: $script"; done

if [[ ${VITE_AUTH_PROVIDER:-} == entra && ${VITE_BYPASS_AUTH:-false} != true ]]; then
  for name in VITE_ENTRA_CLIENT_ID VITE_ENTRA_TENANT_ID VITE_ENTRA_REDIRECT_URI VITE_ENTRA_API_SCOPE; do
    [[ -n ${!name:-} ]] || die "an Entra build needs $name"
  done
fi
env_args=()
while IFS= read -r name; do env_args+=(-e "$name"); done < <(compgen -e | grep '^VITE_' || true)

run="set -e; cd /build/$dir; npm ci --no-audit --no-fund"
for script in "${scripts[@]}"; do run+="; npm run $script"; done

container="$(docker create -i "${env_args[@]}" "$NODE_IMAGE" sh -c "mkdir -p /build && tar -x -C /build && $run")"
trap 'docker rm -f "$container" >/dev/null 2>&1 || true' EXIT
echo "build-dist: $dir: npm ci, npm run ${scripts[*]} in $NODE_IMAGE"
tar -c --exclude=node_modules --exclude=dist --exclude=.env --exclude='.env.*' -- "${sources[@]}" |
  docker start -a -i "$container"
rm -rf -- "$out"
mkdir -p -- "$(dirname -- "$out")"
docker cp "$container:/build/$out" "$out"
[[ -f $out/index.html || -f $out/manifest.json ]] || die "$out has neither index.html nor manifest.json"
echo "build-dist: wrote $out"
