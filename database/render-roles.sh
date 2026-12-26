#!/usr/bin/env bash
# render-roles.sh <prefix> < canonical.sql > environment.sql
#
# Rewrites every canonical role name in roles.txt to its environment name (dev_, uat_ or prod_ plus the canonical
# name) in owner-run SQL, before a DBA applies it. Only whole identifiers change: schemas, columns and names that
# merely contain a role name are left alone, and rendering twice gives the same result.
set -euo pipefail
prefix=${1-}
if [[ ! $prefix =~ ^(dev|uat|prod)_$ ]]; then
  echo "usage: $0 dev_|uat_|prod_ < canonical.sql > rendered.sql" >&2
  exit 2
fi
roles=$(grep -vE '^\s*(#|$)' "$(dirname "$0")/roles.txt" | tr -d '\r' | paste -sd '|' -)
# A role name not preceded by a letter, digit, underscore or dot (a schema-qualified name) and not followed by a
# letter, digit or underscore. Perl is used for its look-arounds, which sed lacks.
exec perl -pe "s/(?<![A-Za-z0-9_.])($roles)(?![A-Za-z0-9_])/${prefix}\$1/g"
