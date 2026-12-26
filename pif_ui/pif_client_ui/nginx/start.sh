#!/bin/sh
set -eu
: "${PIF_GATEWAY_ORIGIN:?Set PIF_GATEWAY_ORIGIN to the gateway HTTP(S) origin}"
# Reject paths and metacharacters before interpolating into JSON and CSP.
if ! printf '%s\n' "$PIF_GATEWAY_ORIGIN" | grep -Eq '^https?://[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?(:[0-9]{1,5})?$'; then
  echo 'PIF_GATEWAY_ORIGIN must be an HTTP(S) origin without a path' >&2
  exit 1
fi
printf '{"apiBaseUrl":"%s"}\n' "$PIF_GATEWAY_ORIGIN" > /tmp/config.json
envsubst '${PIF_GATEWAY_ORIGIN}' < /etc/nginx/nginx.conf.template > /tmp/nginx.conf
exec nginx -c /tmp/nginx.conf -g 'daemon off;'
