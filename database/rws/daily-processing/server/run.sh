#!/bin/sh
set -eu
umask 077
cp /run/secrets/rws_pgpass /tmp/rws_pgpass
chmod 600 /tmp/rws_pgpass
export PGPASSFILE=/tmp/rws_pgpass
if [ "${1:-}" = utrade ]; then
  exec psql -w -X -qAt -v ON_ERROR_STOP=1 -v VERBOSITY=terse
fi
if [ "${1:-}" = outbound ]; then
  exec psql -w -X -qAt -v ON_ERROR_STOP=1 -v VERBOSITY=terse -v "batch_export_date=$2"
fi
if [ "${1:-}" = recovery ]; then
  result=$(psql -w -X -A -t -v ON_ERROR_STOP=1 -v "publication=$2" -v "missed=$3" <<'SQL'
CALL rws_processing.recover_missed(:'publication'::timestamptz,:'missed'::timestamptz,NULL);
SQL
  ) || exit 1
  printf '%s RWS %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$result"
  case "$result" in APPLIED|WITH_EXCEPTIONS|ALREADY_PROCESSED) exit 0;; *) exit 1;; esac
fi
if result=$(psql -w -X -A -t -v ON_ERROR_STOP=1 -c "CALL rws_processing.run_daily_rws_from_gold();"); then
  printf '%s RWS %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$result"
  # The procedure can return FAILED without raising a SQL error. Do not report
  # those calls, disabled processing or a competing batch as successful delivery.
  case "$result" in
    *'|APPLIED'|*'|WITH_EXCEPTIONS'|*'|ALREADY_PROCESSED') exit 0 ;;
    *) exit 1 ;;
  esac
else
  printf '%s RWS database call failed\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" >&2
  exit 1
fi
