# inhousesystems_service agent guide

- Independent Java21/SpringBoot4.1.2 Maven service. No source imports/build contexts from sibling repositories.
- Preserve public endpoint paths, response shapes, verified actor stamps, dates and IDs. Only the private server channel can supply actor context; no browser role headers.
- PDPA and RWS are separate domain packages in one application/build/deployment. Keep both public /api/inhouse-systems prefixes compatible; do not merge their database transactions.
- Database pools: pdpa,rws, with separate restricted URLs. Both now target the inhousesystems database: cars for PDPA, rws for RWS. Preserve separate roles/transactions. Gold/centralised_address remain read-only. Do not import/reset data or change grants as a coding step; the explicit 2026-10-28 operator migration is separate.
- Private report requests use reportType=pdpa-audit or rws-accounts; legacy action-based routing supports older workers. Preserve typed NDJSON streaming and its completion marker.
- Keep domain transaction/audit/outbox and export cancellation/snapshot/lease/expiry semantics. Never modify either existing notification tree.
- PDPA owns outbox capture AND dispatch. Send immutable events to the gateway's private /internal/features/pdpa-notification with its own signed feature assertion, require positive durable ACK, preserve event IDs/leases/retries. No gateway DB dispatch or pdpa-wake callback.
- Package-local common helpers are a compatibility snapshot, not dependencies on gateway source. Coordinate protocol changes through tests/contracts.
- Tests: mvnw.cmd test; Docker build uses Java21. Integration fixtures require opt-in JAVA_TEST_DATABASE_URL and must create disposable databases. Never write real gold/CARS/RWS records for tests.
- Private .env.local and .local/feature-auth/signing.jwk are ignored, never log/commit credentials. No runtime DDL beyond already-existing feature store initialization.
- Validate tests/build/readiness/HTTP contracts and relevant end-to-end behaviour. No commits/pushes/cloud deployment without explicit request.

- Feature channel v2: unique per-service ES256 key, public-only pinned trust registry, 60s destination/method/path-bound assertions. Only gateway assertions may contain a user. Export has service-only report-read/callback permission; never forward saved job roles as authentication or restore the legacy common-key fallback. Coordinate protocol changes across owning services.
- Require all six entries in `workbench-feature-trust`, including `pif-service`, before deployment. Use `allowed()` to authorize each route independently of trust registry membership.

## RDS IAM database authentication (2026-12-18)

In EKS (`DATABASE_AUTH=iam`) this service signs in as its database's one login, `<prefix>inhousesystems_role`, with a
15-minute RDS IAM token (AWS Advanced JDBC Wrapper, `iam` plugin); no database password exists in Secrets, values or
env. The PDPA pool runs as `SET ROLE <prefix>workbench_pdpa_writer`, the RWS pool as
`SET ROLE <prefix>workbench_rws_writer`. `IamDatabase` refuses to start on any other login, database, prefix, TLS setting or session role.
Unset `DATABASE_AUTH` keeps password authentication for local development only.
Platform needs: the pod's IAM role allows `rds-db:connect` on `dbuser:<cluster-resource-id>/<prefix>inhousesystems_role`, and the pod
has egress to the database cluster. UAT uses EKS Pod Identity (`serviceAccount.podIdentity: true`): the platform owns the account, and an AWS association links
the namespace and `serviceAccount.name` to the role. Dev and prod use IRSA: `serviceAccount.roleArn` is set, the role's trust
policy names the service account, and the pod reaches the regional STS endpoint (`sts.<region>.amazonaws.com`, or an STS VPC endpoint). The DBA provisions the login and roles (`database/README.md`, `node database/rds-check.cjs`).
GOLD tables in `gold`/`gold_delta` are local copies the daily database jobs refresh after each publication (no postgres_fdw).
