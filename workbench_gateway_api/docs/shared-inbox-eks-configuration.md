# Shared inbox configuration for the EKS gateway

The storage-split gateway requires an independently deployed in-app inbox service.
The backend image building successfully does not provision that dependency.
Helm intentionally refuses blank `sharedInbox.url` / `sharedInbox.secretName`.
There is no fallback to the old Workbench notification SQL store.

## Confirm the deployed dependency

Ask the EKS operator for:

- The private in-app inbox base URL (the service listens on8083 in local source;
  use its actual deployed Service port).
- The existing Kubernetes Secret name and data-key name for the key used by that
  inbox's `INBOX_GATEWAY_KEY_FILE`. The gateway must mount the same key.
- Confirmation that the inbox has the migrated `sharedservices` database tables,
  matching broker/routes configuration and passing readiness.

Names/metadata only can be listed safely:

```bash
kubectl -n dev get services
kubectl -n dev get deployments
kubectl -n dev get secrets -o custom-columns=NAME:.metadata.name,TYPE:.type
```

Do not send Secret YAML/JSON, key values, tokens or passwords. The inbox key is
independent of the feature-service and Workflow/Case keys; do not substitute one.
Do not generate a new gateway-only key: the receiver would reject it.

The shared-services update adds an EKS descriptor/chart at
`services/notification_inbox_service/deployment`, deploying
`shared-inbox:8083`. See that repository's `EKS-SETUP.md` for its database, broker
and Secret prerequisites. Deploy it first; it is distinct from email `notification`.
The backend values now already select `http://shared-inbox:8083`, Secret
`shared-inbox-credentials` and data key `gateway.key`, matching that new chart.
No Bitbucket inbox variables are needed for these defaults. They describe the
intended deployment; they do not mean it already exists or is ready in EKS.

## Supply the verified values

The existing `sharedInbox` fields in `deployment/dev.yaml` are filled for the
sharedservices chart. If the operator uses different names/endpoints, override
those values or set these optional Bitbucket repository variables:

| Variable | Required value |
|---|---|
| `SHARED_INBOX_URL` | Actual private inbox base URL |
| `SHARED_INBOX_SECRET_NAME` | Existing Secret in namespace `dev` |
| `SHARED_INBOX_SECRET_KEY` | Existing data key; defaults to `gateway.key` |

These variables contain names/URLs, never the credential itself. Nonempty pipeline
variables override only the matching Helm settings. The deploy script checks a
supplied Secret/key exists before Helm upgrade; it does not create/change the key.
If the Secret is unreadable, the runner needs Secret `get` permission in `dev`.
The receiver's matching key and readiness still require operator confirmation.

Commit/push configuration changes and run the new commit's pipeline. Updating
repository variables alone can be followed by rerunning the failed deploy step.
Do not restore gateway database credentials as a workaround.

## Local regression check

Uses fixture values and a fake kubectl; no AWS/Kubernetes connection or credentials:

```powershell
docker run --rm --entrypoint sh -v "${PWD}:/workspace:ro" -w /workspace alpine/helm:3.17.3 -c 'apk add --no-cache jq >/dev/null; mkdir -p /tmp/check; cp -R deployment /tmp/check/; find /tmp/check -name "*.sh" -exec sed -i "s/\r$//" {} +; cd /tmp/check; bash deployment/test/shared-inbox.sh'
```
