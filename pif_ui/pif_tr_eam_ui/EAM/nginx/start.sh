#!/bin/sh
# Renders /tmp/nginx.conf from the image's template with PORTAL_BACKEND_URL, the origin nginx proxies /api/ to, then
# starts nginx from it, so the root filesystem stays read-only (only /tmp is writable). The value is validated first
# because it is interpolated into the configuration.
set -eu
: "${PORTAL_BACKEND_URL:?Set PORTAL_BACKEND_URL to the portal API's HTTP(S) origin}"
case "$PORTAL_BACKEND_URL" in
  *[!A-Za-z0-9.:/-]*) valid=false ;;
  *) if printf '%s' "$PORTAL_BACKEND_URL" | grep -Eqx 'https?://[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?(:[0-9]{1,5})?'; then
       valid=true
     else
       valid=false
     fi ;;
esac
if [ "$valid" != true ]; then
  echo 'PORTAL_BACKEND_URL must be an HTTP(S) origin without a path, e.g. http://workbench-api:4000' >&2
  exit 1
fi
envsubst '${PORTAL_BACKEND_URL}' < /etc/nginx/nginx.conf.template > /tmp/nginx.conf
exec nginx -c /tmp/nginx.conf -g 'daemon off;'
