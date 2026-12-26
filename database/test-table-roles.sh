#!/usr/bin/env bash
# Exact role set, including notification, the one ambiguous name the SQL renderer leaves alone.
set -euo pipefail
cd "$(dirname "$0")"
fail() { echo "FAIL: $*" >&2; exit 1; }
table=$(grep -vE '^\s*(#|$)' rds-accounts.tsv | tr -d '\r' | awk -F'\t' '{print $4; n=split($5,l,","); for(i=1;i<=n;i++) print l[i]}' | sort -u)
listed=$( (cat roles.txt; printf '%s\n' notification) | tr -d '\r' | grep -vE '^\s*(#|$)' | sort -u)
missing=$(comm -23 <(echo "$table") <(echo "$listed"))
extra=$(comm -13 <(echo "$table") <(echo "$listed"))
[[ -z $missing ]] || fail "in the table but not roles.txt: $(echo $missing)"
[[ -z $extra ]] || fail "in roles.txt but not the table: $(echo $extra)"
printf '%s\n' "PASS roles.txt matches the RDS accounts table ($(echo "$table" | wc -l) roles)"
