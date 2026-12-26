# CDB service

- Independent Java21/SpringBoot4.1.2 owning service; no sibling source/build imports.
- The user authorizes audited create/edit through appshell > gateway > this service.
  Keep the restricted reader and separate transactional writer. GOLD is read-only.
  Apply reviewed operational guard migrations; no jobs, imports, or identity relinking.
- Preserve gateway v2 ES256 verified-user assertions, cdb audience, exact method/path/query,
  60-second lifetime and gateway-only user assertions. The optional export public pin
  permits service-only POSTs to the five exact /internal/reports read endpoints;
  it grants no public API or mutation access. No browser identity/role/common-key trust.
- Private signing material stays ignored under .local; do not rotate existing peers.
- Future live static data resolves GOLD first. CDB fallback is limited to necessary
  unmatched associated people/DA fields with provenance and manual-override protection.
- IDs/account numbers are display/search copies, never substitutes for native linkage keys.
  Multiple accounts derives by each legal holder/applicant ID; no extra relation table.
- Keep AML and tax assignment scopes separate, including joint account and holders.
- Test using synthetic keys/data. Never write production CDB/GOLD for tests.
- Deploy only the owning service on the existing external network. No database or
  unrelated infrastructure/container replacement, commits/pushes or cloud rollout is implied.


## RDS IAM database authentication (2026-12-18)

In EKS (`DATABASE_AUTH=iam`) this service signs in as its database's one login, `<prefix>cdb_role`, with a
15-minute RDS IAM token (AWS Advanced JDBC Wrapper, `iam` plugin); no database password exists in Secrets, values or
env. The reader pool runs as `SET ROLE <prefix>cdb_service_reader`; the optional writer pool as
`SET ROLE <prefix>cdb_service_writer`. `IamDatabase` refuses to start on any other login, database, prefix, TLS setting or session role.
Unset `DATABASE_AUTH` keeps password authentication for local development only.
Platform needs: the pod's IAM role allows `rds-db:connect` on `dbuser:<cluster-resource-id>/<prefix>cdb_role`, and the pod
has egress to the database cluster. UAT uses EKS Pod Identity (`serviceAccount.podIdentity: true`): the platform owns the account, and an AWS association links
the namespace and `serviceAccount.name` to the role. Dev and prod use IRSA: `serviceAccount.roleArn` is set, the role's trust
policy names the service account, and the pod reaches the regional STS endpoint (`sts.<region>.amazonaws.com`, or an STS VPC endpoint). The DBA provisions the login and roles (`database/README.md`, `node database/rds-check.cjs`).
GOLD tables in `gold` are local copies the daily database jobs refresh after each publication (no postgres_fdw).
