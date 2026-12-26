# PIF Service

## Standalone TR/EAM portals

The sibling `PIF_TR_EAM_UI` workspace now contains independently deployable authenticated
TR/EAM frontends. See its `POST_IMPLEMENTATION_CHECKLIST.md` for local URLs, explicit
identity/account mappings, remaining Entra admin setup and the unimplemented secured
Workflow/Case connection. Portal mode and its workflow commands default disabled.
Existing Workbench APIs retain their private Gateway channel. No automatic user grants.

Serving startup no longer applies schema changes. After verifying the jar, provide
`DB_URL`, `DB_USERNAME` and `DB_PASSWORD` securely and run:

```text
java -jar target/pif-service-<pom-version>.jar --migrate-only
```

Only then start serving replicas. The dev Helm chart runs that same image as a gated
pre-install/pre-upgrade Job. Local portal Compose runs a separate migration-only service.
Do not start the complete application merely to create tables or restart legacy writers.
V10/V11 add explicit portal mappings, immutable per-client notice snapshots and acceptance.
Owner-run mapping scripts are in `database/`; the production register remains undecided.

For local TR draft-screen testing, [sample-local-orders.sql](database/sample-local-orders.sql)
creates three clearly marked synthetic Received orders, source emails and audit records.
Set its `input_tr_code` to an existing enabled TR mapping and follow the
[sample instructions](database/sample-local-orders.md). It preserves edits on rerun,
grants no access and creates no cases, messages or EAM notices. Sample clients remain
unregistered so register validation is not bypassed.


The build targets Java 21, Spring Boot 4.1.2 and springdoc 3.2.0. OrderService uses
the repository's all-status list/count and content-update APIs; edits preserve
extended order content, and Submit pins the current template versions. Regression
tests cover editing, stale versions, repeat submission and paging. See the workspace Source repository's
`docs/spring-boot-4.1.2-upgrade-report.md` for validation and source-only release status.

Automates the PIF email for structured product orders (see the PIF Workflow Business Proposal, Phase 2). A TR
emails the order to the order mailbox; this service checks the sender, extracts the order, opens a case in the
workflow platform, serves the review API, and on Submit sends the client PIF email and the internal order email
through the shared Notification Service.

This is the **Phase 2 skeleton**: extraction is rule-based (`KeyValueQuoteExtractor`) until the Amazon Bedrock
extractor replaces it, the mailbox is Mailpit locally (Microsoft Graph later), the TR and client register is a local
fixture. A separate **local test workbench** now supports pasted emails, optional Bedrock extraction, review and
capture-only email previews; the live service still uses the rule-based extractor.

## Extract an email with Postman

`POST /api/v1/extractions` is a synchronous endpoint in the normal PIF application. When enabled, it accepts an email,
calls an OpenAI model through AWS Bedrock and returns extracted trade/client references, evidence, warnings and usage.
It creates no order or case and sends no email. No sender/TR register entry is required.

Across the single-email and ZIP batch tests, the backend reads the email and extracts its plain-text body before
inference (HTML-only bodies are converted to text). The Bedrock user message is the subject and that body
(`BedrockOrderExtractor.emailText`), each in its own XML tag (`<subject>`, `<email_body>`; a closing tag inside the
email loses its slash), alongside the extraction instructions/schema. Envelope/MIME headers, HTML and
attachments are not sent. Source evidence is checked against the subject and body.

Email previews retain the original HTML separately as `htmlBody`; `.eml` MIME alternatives and Outlook `.msg`
HTML bodies keep their tables and formatting. Migration `V3__batch_test_email_html.sql` adds a nullable display-only
column. HTML is never included in an extraction claim or Bedrock request. The frontend must sanitize it and render
it in an isolated, script-free iframe with external content blocked. Plain-text and older stored emails fall back
to text; re-upload old runs to retain their HTML. HTML over 1,000,000 characters also falls back to complete text
rather than displaying truncated markup. Embedded/remote images and RTF-only formatting are not reconstructed.

In Postman, use the normal service URL `http://127.0.0.1:8083/api/v1/extractions`, or
`http://127.0.0.1:8086/api/v1/extractions` for the currently running loopback test application. Headers:

```text
Content-Type: application/json
```

The server authenticates with AWS SDK SigV4 using its AWS profile or workload IAM role. No Bedrock API key is
needed in Postman or `application.yml`; legacy key headers are ignored. Set `AWS_PROFILE` for local development
and log in with `aws sso login --profile <profile>`. Deployed workloads use the default SDK role credential chain.
The endpoint uses the existing private service/gateway boundary; no public ingress was added.

Body → raw → JSON:

```json
{
  "subject": "Synthetic FCN order",
  "body": "Issuer: Example Bank\nProduct: FCN\nCurrency: USD\nTenor: 6M\nSize: USD 100,000\nStrike: 80%\nCoupon: 12%\nClient account 1000123: USD 100,000"
}
```

Only `body` is required (maximum 100,000 characters). `subject` is optional (maximum 1,000). The configured model is PIF's
application inference profile `arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck` (`PIF_BEDROCK_MODEL`; the ARN's Region must
equal `PIF_BEDROCK_REGION`, `ap-southeast-1`), so Bedrock bills the calls under its cost allocation tags. **Live extraction is disabled by default**
(`PIF_BEDROCK_ENABLED=false`): valid requests return 503 `BEDROCK_EXTRACTION_DISABLED` before creating an AWS client.
This applies to the Postman endpoint and the workbench's Bedrock option. The user approved global inference for
the local pilot on 27 October 2026; that launch explicitly sets `PIF_BEDROCK_ENABLED=true`. Processing may occur
outside Singapore. The live synthetic check reached AWS but failed with an explicit deny in an AWS Organizations
service control policy. `BEDROCK_ORGANIZATION_POLICY_DENIED` requires an AWS administrator to review the policy;
changing API keys or adding an IAM Allow cannot override an applicable explicit SCP Deny.
Region/model overrides are `PIF_BEDROCK_REGION` and `PIF_BEDROCK_MODEL`. Invalid input returns 400; Bedrock/model
failures return a specific `BEDROCK_*` code with safe AWS status/request-ID metadata, without a rule-based fallback.
Missing credentials, authentication, permissions, model/profile requirements and TLS/connectivity errors are distinct;
timeouts return 504 and throttling returns 503. Raw AWS exception messages, keys and email contents are not logged.
Malformed/incomplete model output returns 502 `EXTRACTION_FAILED`. Extracted client references are unverified;
this endpoint does not resolve them against the register. Allow up to 180 seconds for inference in Postman.

Import [the Postman collection](docs/pif-extraction.postman_collection.json) for a ready-made request.

`BEDROCK_MODEL_ACCESS_NOT_ENABLED` means AWS could not activate the model's Marketplace subscription. An AWS
administrator must complete model activation for the account where required by the selected model.
After activation, the application role only needs inference permissions, not Marketplace subscription permissions.
See [AWS model access prerequisites](https://docs.aws.amazon.com/bedrock/latest/userguide/model-access.html).

## Paste-and-test workbench

Run from this repository with Java 21 and Maven 3.9 on your path:

```powershell
.\scripts\run-manual.ps1
```

Open **http://127.0.0.1:8086**. Load the synthetic example, extract, edit the terms and client allocations,
save/validate, preview the client and Products Desk emails, then **Capture emails**. Return for correction captures
one email to the TR instead. Nothing is delivered. Use **Download test result** to retain the source, extraction,
edits/history and captured messages as JSON; refreshing the browser clears the draft.

The default **offline rule-based parser** needs no AWS account. To configure **OpenAI on AWS Bedrock**, log in with
an approved AWS SSO profile and start the runner (global routing is approved for this local pilot):

```powershell
$env:AWS_PROFILE = "your-approved-profile"
aws sso login --profile $env:AWS_PROFILE
$env:PIF_BEDROCK_REGION = "ap-southeast-1"
$env:PIF_BEDROCK_MODEL = "arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck"
$env:PIF_BEDROCK_ENABLED = "true"
.\scripts\run-manual.ps1
```

The AWS identity needs `bedrock:InvokeModel` on the configured model and any account-required model access. The
region and model are configurable; the runner never chooses a cross-region profile or falls back to the offline
parser. The pasted subject and body are sent to Bedrock when selected. Use approved data and AWS access through your
organisation's STS/SSO setup, not embedded credentials. Authentication explicitly selects SigV4, so stale
`AWS_BEARER_TOKEN_BEDROCK` or `aws.bearerTokenBedrock` settings cannot override a profile or role. The default
credential chain still checks static AWS access-key environment variables before profiles; remove expired static
credential variables from the app's environment when selecting SSO. Global inference approval applies to this local
pilot; confirm routing and model access for any other environment before enabling it. The service never enables itself.

Every Converse call ends its system prompt with a cache point (`BedrockOrderExtractor.CACHE_POINT`): the prompt and
output contract are the same on every call, so Bedrock caches them for about five minutes and bills later reads at the
cache rate; the email after the cache point is never cached. Bedrock's `inputTokens` is then the uncached part only,
and the pages show the cached read and written tokens beside it. Below the model's minimum prefix (1,024 tokens for
Claude Sonnet 5) Bedrock silently skips the cache, and both cache counts stay 0. Caching needs a model that supports
it; remove the cache point before configuring one that does not.

If organisational policy disables PowerShell scripts, leave that policy in place and start the built Java application
directly from this repository. This needs no `.ps1` launcher or execution-policy change:

```powershell
$jar = (Get-ChildItem target/pif-service-*.jar).FullName
java "-Dloader.main=com.uobkh.pif.manual.ManualPifApplication" -cp $jar `
  org.springframework.boot.loader.launch.PropertiesLauncher --server.port=8086
```

Keep that terminal open. Java inherits `AWS_PROFILE` from the launching environment and uses the same logged-in
SSO profile. The jar comes from `mvn -B -ntp verify`; its normal deployment entry point is unchanged. Select
**AWS Bedrock** on the page or use Postman; both report disabled until live extraction is explicitly enabled.

The runner uses the [Bedrock Converse API supported by GPT-5.6 Sol](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-openai-gpt-56-sol.html).
It requests JSON and validates the closed schema locally, withholds values without matching literal evidence and
requires review of extraction warnings. Reasoning blocks are not returned or logged. It does
not measure accuracy against verified results; the sample emails have no gold labels yet.

This standalone entry point binds only to loopback, keeps draft state in the browser tab and reuses `OrderEditor`,
`OrderValidation` and `EmailPlanner`. It needs **no Graph, PostgreSQL, RabbitMQ, Case API, Workflow Service or
Notification Service**. Client addresses/ownership come from the synthetic register, and previews use a local
template snapshot (version 1), not live Notification Service templates. For a local private register file, set
`PIF_REGISTER_FILE=file:C:/path/outside/repo/register.json` before starting; never commit real data.

This exercises the local business flow through email capture. Live case creation, durable audit, transactional
outbox, broker dispatch, SES delivery, EAM/client acceptance, reminders and inbox/spam throughput need the integrated
environment described below. Manual routes are disabled in the normal service and are not added to deployment
ingress. Do not expose this test runner through a proxy or use its browser-held draft as a production API.

Launcher options: `-Port 8087`, `-Maven C:/path/to/mvn.cmd`, `-MavenRepository C:/path/to/.m2/repository`.
Stop with Ctrl+C. Windows launches and tests use the build directory for the JVM's temporary selector sockets.

## Microsoft Graph mailbox intake

With `PIF_MAILBOX_PROVIDER=GRAPH` the order mailbox is read from Microsoft 365 (package `intake/graph`, migration
`V9__graph_mailbox_intake.sql`):

1. **New mail is found** by Graph change notifications (public gateway route `/api/pif-mailbox/notifications`,
   checked against the secret `clientState`) and by an inbox delta poll every `PIF_GRAPH_DELTA_INTERVAL` (5 min),
   which also catches anything a notification missed. Each Graph message id is recorded once in `mailbox_event`. The
   first sync records nothing from before it. Without `PIF_GRAPH_WEBHOOK_URL` (EKS dev, which Graph cannot reach) no
   subscription is made and the poll alone runs.
2. **Each event is fetched** (the message's MIME) and gated: automatic mail is set aside, then the sender must be
   authenticated by Exchange (`SenderCheck.authenticate`: one From, not sent on behalf, allowed domain, Exchange's
   internal stamps for `PIF_GRAPH_TENANT_ID`, or DMARC/compauth for external mail). The verdict is stored on
   `inbound_email`; rejected emails are listed by `GET /api/v1/intake/rejections`.
   With `PIF_ENTRA_SENDER_CHECK_ENABLED=true` (EKS dev), the authenticated sender must first exist and be `ACTIVE` in
   shared Entra's synchronized directory. PIF calls `POST /internal/directory/users/lookup` with a gateway-issued
   service JWT (audience `entra`, scope `directory.lookup.service`). Set `ENTRA_SERVICE_URL` to the service origin;
   HTTPS is required unless `PIF_ENTRA_INSECURE_HTTP=true` is explicitly set for dev HTTP testing. The lookup checks
   the exact email and the same local part at the two agreed corporate domains, `uobkh.com` / `uobkayhian.com`.
   Different Entra identities across those aliases are rejected as ambiguous. `SENDER_NOT_IN_DIRECTORY`,
   `SENDER_DISABLED`, `SENDER_SUSPENDED`, `SENDER_DELETED` and `SENDER_AMBIGUOUS` identify directory rejections.
   Only Mastersearch supplies optional TR/EAM dealer codes and account ownership; an active Entra user with no dealer
   code is accepted with unresolved sender ownership. Such an order remains visible to PIF Review, but its case is
   held with an explicit `caseError` and its blocking `SENDER_OWNERSHIP_UNRESOLVED` check until a real owner is known;
   PIF never invents a code or borrows one from a client. Failed credentials, malformed replies and unavailable
   services produce retryable `DIRECTORY_UNAVAILABLE`, never a permanent missing-user rejection. The Entra gate
   defaults off for standalone local fixtures. Deploy the Entra lookup and gateway grant before enabling it in PIF.
3. **Accepted emails go to Bedrock** (`IntakeExtractionRunner`) with the prompt and contract saved on the Bedrock
   test pages, and `PIF_EXTRACTION_THINKING` / `PIF_EXTRACTION_EFFORT`. The clients, warnings, raw reply, request and
   tokens are kept on the email. An empty answer sets the email aside as `NOT_AN_ORDER`.
4. **The order is made** (`MailboxOrders`): each client's ownership comes from the directory (`OWN_TR`, `EAM`,
   `OTHER_TR`, `NOT_FOUND`, `MISSING`; only the first two may be submitted). When sender ownership is resolved, the
   case opens through Case API's service intake route (`POST /api/v1/internal/cases/pif-intake`, idempotent on the
   order id). A sweep every minute retries orders and cases that could not be made.

### Manual email upload while Graph setup is pending

The temporary Workbench `pif-test` module can submit a real `.eml` file through the same intake gates while Microsoft
Graph mailbox setup is pending. The routes use the existing `PIF_BEDROCK_TEST_ENABLED` flag and the same configured
roles (by default `superadmin`); they never return the email body or model output:

```sh
curl -X POST "http://<workbench-gateway>/api/pif-test/intake/emails" \
  -H 'Content-Type: message/rfc822' --data-binary @order.eml
curl "http://<workbench-gateway>/api/pif-test/intake/emails/<inbound-email-id>"
```

The upload is limited to 10 MiB and is keyed by `manual:<sha256>` of the bytes, so retrying the same file returns the
existing inbound row rather than creating another order. Automatic-mail, sender authentication/domain and active
dealer checks are unchanged because the upload calls `GraphIntake`; an accepted row waits for the normal Bedrock
extraction worker and then the normal mailbox order/case path. The upload response contains `inboundEmailId`,
`outcome`, `rejectionCode` and `rejectionReason`; polling additionally contains `extractionStatus`,
`extractionErrorCode`, `orderId`, `orderStatus`, `caseNumber` and `caseError`. `POST .../{id}/case` is available for an
explicit retry through `CaseStarter.startFromMailbox`.

Re-uploading a file rejected before extraction re-runs those intake gates and updates the same row's verdict, so an
allowlist correction can be retried without changing the original email. It preserves the first uploader. Accepted
emails, emails already extracted and Graph redeliveries retain their existing results and never create a second order.
If the dealer directory cannot answer, the upload returns HTTP 503 `DIRECTORY_UNAVAILABLE`; retry the same file once
the dependency is available. An unavailable directory is never recorded as an unregistered sender.

The dev sender allowlist includes `uobkh.com` and `uobkayhian.com`. Master Search treats these two domains as aliases
for the same case-insensitive email local part when resolving the registered TR/EAM; other domains retain exact
address matching. Original sender headers and sender-authentication checks are preserved.

### PIF Review test email delivery

The EKS dev test deployment sets `PIF_TEST_RECIPIENT_OVERRIDE=aaronsohyh@uobkh.com`. Every PIF email plan (client,
TR/return and Products Desk/group delivery) uses that sole To address, with original CC and recipient groups removed
before the notification command enters the outbox. Preview shows the same effective destinations. Order ownership,
original contact data, templates, per-client email separation and notification IDs retain their existing behavior.
The setting defaults to empty; startup refuses it under `uat`/`prod` or with the PIF Review test feature disabled.
It applies to PIF emails in this dev deployment, including mailbox orders reviewed there. The Notification Service
must allow the exact test address in its delivery allowlist. This change does not replay past notifications.

Each new case also carries `pifNotificationTo` and `pifNotificationRecipientName` for the designer workflow's EAM
notification. PIF sets them from the stored sender's email and name, using the sender's address as a name fallback.
The same dev override replaces the notification address while keeping the sender's name and case ownership. Deploy
this PIF payload change before publishing a workflow version that reads these variables.

The existing schema has no uploader column, so the gateway actor is retained in the service log (with the hash and
outcome only); no address or email content is logged.

For EKS dev polling, provision the `dev/pif-service-graph-mailbox` Kubernetes Secret
through the approved secret-management process before merging the deployment. Use the dedicated
Entra app's `PIF_GRAPH_TENANT_ID` and `PIF_GRAPH_CLIENT_ID`, the approved shared mailbox object ID
or UPN as `PIF_GRAPH_MAILBOX`, and the app credential as `PIF_GRAPH_CLIENT_SECRET`. The chart
mounts the credential read-only and sets `PIF_GRAPH_CLIENT_SECRET_FILE`. Grant app-only
`Mail.Read` scoped to that mailbox in Exchange Online and allow outbound HTTPS to
`login.microsoftonline.com` and `graph.microsoft.com`.

The dev deployment leaves the callback URLs and `clientState` unset. The poller runs every five minutes by default.
After the first sync saves its cursor, send a synthetic order email from an authenticated, allowed sender.
Confirm that intake created a `mailbox_event` with `source=DELTA`, then check the order or the intake rejection.
Background calls need `SERVICE_AUTH_ENABLED=true`, `SERVICE_AUTH_GATEWAY_URL`, the pod's projected
service-account token (`SERVICE_AUTH_WORKLOAD_TOKEN_FILE`), and the gateway grants for
`system:serviceaccount:dev:pif-service`. Use Mailpit for local development.

## Inbound email archives in S3

Normal mailbox intake first commits the complete MIME email (including attachments) to `inbound_email.raw_mime`.
The optional archive worker then uploads those exact bytes to S3 as `message/rfc822`. Both accepted and rejected
emails are archived, including existing inbound rows when the worker is first enabled. Temporary pasted-email
and batch-test endpoints are outside this archive flow. Outgoing client/order emails still belong to the shared
Notification Service; this change does not archive its SES deliveries.

Each replica claims work using a database lease and `FOR UPDATE SKIP LOCKED`. The destination is pinned before
upload; the object key is `<prefix>/<SHA-256-of-MIME>.eml`, without subject, sender or client identifiers.
Conditional writes prevent overwriting an existing object. Uploads include a SHA-256 checksum, and a subsequent
`HeadObject` verifies the stored checksum and byte count before the row becomes `ARCHIVED`. The bucket, key,
checksum, size, version ID (when versioning is enabled) and archive timestamp remain in RDS.

Failures leave the database MIME intact and retry after a delay. Expired claims are recoverable after a pod
restart; an old worker cannot complete a newer worker's claim. Logs contain row IDs and error codes only.
The worker processes one email at a time per replica, in memory, without local files. Parsed text, order data and
review APIs continue to use RDS.

| Environment variable | Default | Purpose |
|---|---|---|
| `PIF_EMAIL_ARCHIVE_ENABLED` | `false` | Enable the archive worker after platform setup |
| `PIF_EMAIL_ARCHIVE_BUCKET` | blank | Required bucket name when enabled |
| `PIF_EMAIL_ARCHIVE_REGION` | blank | Required bucket region when enabled |
| `PIF_EMAIL_ARCHIVE_PREFIX` | `pif/inbound` | Use a separate prefix per environment |
| `PIF_EMAIL_ARCHIVE_EXPECTED_BUCKET_OWNER` | blank | Recommended: expected 12-digit bucket-owner account ID |
| `PIF_EMAIL_ARCHIVE_KMS_KEY_ID` | blank | KMS key ARN; blank uses the bucket's default encryption |
| `PIF_EMAIL_ARCHIVE_RETAIN_DATABASE_COPY` | `false` | Remove raw MIME from RDS only after verified upload; `true` retains a duplicate |
| `PIF_EMAIL_ARCHIVE_BATCH_SIZE` | `5` | Maximum sequential emails per poll, per replica (1–20) |
| `PIF_EMAIL_ARCHIVE_POLL_INTERVAL_MS` | `5000` | Delay between completed polls |
| `PIF_EMAIL_ARCHIVE_LEASE` | `2m` | Claim lease; must exceed twice the API timeout plus five seconds |
| `PIF_EMAIL_ARCHIVE_RETRY_DELAY` | `1m` | Delay before retrying a failed archive |
| `PIF_EMAIL_ARCHIVE_API_CALL_TIMEOUT` | `20s` | Timeout per S3 API call, at most one minute |

S3 is the primary raw-email archive (user decision, 12 November 2026):
`PIF_EMAIL_ARCHIVE_RETAIN_DATABASE_COPY=false` is the default. Validate bucket permissions and retention before
enabling archiving. RDS still holds the raw staging copy while upload is pending or failing. Setting the flag to
`true` explicitly retains a permanent duplicate; changing it only affects subsequently completed archives,
not already-archived rows.
Removing a `BYTEA` value makes database space reusable after PostgreSQL maintenance; it does not shrink allocated
RDS storage automatically. Parsed text and metadata remain sensitive and still need normal database protection.

Platform setup (not provisioned by this service):

1. Create a private bucket with Block Public Access, TLS-only access, appropriate encryption, and approved
   versioning/lifecycle/retention settings. Keep archived objects for the required business retention period;
   do not expire them while database references are still required. Object Lock, if required, is a bucket policy
   and provisioning decision rather than a guarantee supplied by the worker.
2. Grant the pod's STS workload role the prefix-scoped permissions in
   [the IAM policy template](deployment/iam/email-archive-policy.example.json), replacing all placeholders.
   With SSE-KMS, the key policy must also permit the role. Upload and checksum verification need
   `kms:GenerateDataKey` and `kms:Decrypt`; no S3 delete, ACL or bucket-list permission is needed.
3. Permit HTTPS to the regional S3 endpoint through the approved VPC endpoint/network egress path, along with
   the existing workload-identity STS path. Update the cluster NetworkPolicy/endpoint policies where applicable.
   EKS uses the existing service-account role/OIDC flow; no static credentials or writable volume is needed.
4. Supply the bucket, region, expected owner and KMS key in environment configuration, then enable archiving.
   Monitor `archive_status`, `archive_attempts`, `archive_retry_at` and `archive_error_code` on `inbound_email`.
   A persistent failure retains raw MIME in RDS and requires investigation; retries have no fixed attempt limit.

The service does not currently expose an archive-download endpoint or delete S3 objects. Authorized operational
retrieval can use the stored bucket/key/version through the approved AWS role. Changing a configured bucket or
prefix does not move already-pinned or completed archives; migrate those explicitly if needed.

## How it fits

The [target PIF architecture](docs/pif-architecture.md) covers Microsoft 365 intake,
burst handling, extraction, review, dispatch and EAM/client acceptance. It
distinguishes the current skeleton from the proposed live implementation. Detailed
designs: [AI extraction](docs/ai-extraction-pipeline.md) and
[Microsoft 365 intake](docs/microsoft-365-intake.md).

```text
TR ─email─► order mailbox ─► pif-service: sender check ─► extract ─► POST Case API /cases (request type PIF_ORDER)
                                                                         │ starts the pif_order workflow
pif_order (Flowable, Workflow Service):
  [Verify order] ── Submit ─► [Send PIF and order emails] ─ SENT ─► case COMPLETED
        ▲                        (pif.send-order) ─ NOT_SUBMITTED ─┘ back to Verify
        └── Return ─► [Notify TR of return] (pif.return-order) ─► case RETURNED
```

- **This service owns** the order: raw email, extracted fields with their source (pasted quote, free text,
  edited), edits with versions, clients resolved from the register, and an append-only history.
- **The workflow owns** the stages and the Verify task. Its two external steps reach this service only through
  RabbitMQ: Workflow Service publishes `workflow.task.v1` to the `workflow.tasks` exchange (queue `pif.tasks`), and
  this service replies with `workflow.task-result.v1` to `workflow.task-results`.
- **Two HTTP calls** go the other way, both on a user action: create the case (Case API) and complete the Verify
  task with the decision (Workflow Service). The decision is stored here first, so a failed call is retried by
  sending the same request again.
- **All outgoing messages** (notification commands and task results) go through a transactional outbox with
  publisher confirms, so they leave only if the change that caused them commits.
- **Only an order this service marked SUBMITTED is sent**, at the version the workflow names. A Verify task
  completed elsewhere (for example on the Cases screen) gets `NOT_SUBMITTED` and returns to Verify.
- **Client names and addresses come from Client 360** (`ClientContacts`, by the extracted `clientId`, which is the
  account number; the local register fixture with `PIF_CLIENT_CONTACTS_PROVIDER=LOCAL`), never from the email. The
  client email carries no reoffer price (internal fee information); the Products Desk email does.

Workflow Service's `EXTERNAL_TASK` activity and Case API's `RETURNED` status are separate changes in
`flowable-engine`; the PIF workflow does not run end to end without them.

### Broker connection and TLS

PIF uses Spring Boot's RabbitMQ connection factory for task intake and outgoing task results/notification commands.
Local/dev keep their existing plain AMQP defaults. UAT/prod use the managed broker's TLS endpoint;
the ROSA overlay templates set TLS on and port 5671, with the broker hostname left as `<broker-host>`
until DevOps supplies it. Passwords remain in the existing Kubernetes Secret; no broker or Secret is
provisioned by this change.

| Environment variable | Default | Purpose |
|---|---|---|
| `RABBITMQ_HOST` | `localhost` | Broker DNS name; it must match the server certificate |
| `RABBITMQ_PORT` | `5672` | Set to the TLS endpoint's port, normally `5671`, when enabling TLS |
| `RABBITMQ_TLS` | `false` | Enable TLS for host/port configuration |
| `RABBITMQ_VHOST` | `/` | Environment's centrally provisioned vhost |
| `RABBITMQ_USERNAME` | `pif-service` | PIF's own broker user |
| `RABBITMQ_PASSWORD` | local fixture only | Supplied by Secret in deployed environments |
| `SPRING_RABBITMQ_ADDRESSES` | unset | Optional native Spring address list, e.g. `amqps://broker.example.com:5671` |

The dev chart exposes the non-secret settings as `rabbitmq.host`, `port`, `tls`, `virtualHost`, and
`addresses`. Empty `addresses` uses host/port. A nonempty value sets `SPRING_RABBITMQ_ADDRESSES` and
overrides host/port; usernames and passwords stay in separate configuration. Do not put credentials
in address URIs, and use one scheme throughout a list. Spring treats a URI scheme as authoritative:
`amqps://` enables TLS even if `RABBITMQ_TLS=false`; `amqp://` selects plain AMQP even if the flag is true.
UAT/prod must use only `amqps://` addresses, or leave addresses unset and use TLS-enabled host/port.

Certificate-chain validation and hostname verification stay enabled. With no custom truststore,
the client uses the JVM's public trust roots; no insecure trust manager or hostname bypass is installed.
For a private CA, use the standard Spring RabbitMQ truststore settings with a read-only mounted Secret,
approved by the platform team. Configuration and Secret changes require a rollout restart.

Before promotion, DevOps must supply the endpoint, vhost/user permissions and credential Secret, allow
egress to the broker TLS port through ROSA NetworkPolicy/security groups (and mesh controls if present),
and verify the certificate and AMQP connection from the deployed image. The shared access specification
is `services/flowable_engine/contracts/messaging/broker-access.md`. The focused configuration tests exercise
the real client factory and its hostname socket configuration; they do not certify a live Amazon MQ endpoint.

### Task retries and upgrade

Send commands and Return notices are queued at most once per `(orderId, orderVersion, topic)`.
New requests for completed work receive the original business result with their own request/task IDs.
The order row lock serializes replicas; notification commands, handled results and replies commit together.
Late requests for older returns cannot change a corrected order, and a notice already handled manually
by ops is not sent again. V17 records the requested version and
backfills successful legacy requests from their audit history, preserving deduplication across upgrades.

An unknown order, unsupported topic or invalid order ID/version produces a correlated `FAILED` result
with a safe `errorCode`. Database or other transient exceptions roll back and requeue the request.
`pif.tasks` is a quorum queue with `x-delivery-limit=5` and dead-letters to `pif.tasks.dlq` when that
limit is exceeded; malformed/untrusted requests go directly to the DLQ. Template rendering and actual
delivery still belong to Notification Service after it accepts the outbox command.

Before deploying this queue declaration to an environment with different queue arguments (including
an existing classic queue or a quorum queue without the delivery limit), arrange a controlled queue
recreation: pause its producers/consumers, drain or preserve pending work, then recreate `pif.tasks`
with the new arguments and restore its binding. RabbitMQ otherwise rejects redeclaration with
`PRECONDITION_FAILED`. Never delete a queue containing pending work. This is an operator step;
the service does not delete or purge queues. Ship this deduplication before enabling the BPMN timeouts.

`pif.tasks` is bound to Workflow Service's `workflow.tasks` exchange, which only Workflow Service declares. With
workers enabled, `messaging/TaskTopologyKeeper` re-declares pif-service's own topology (dead-letter exchange, `pif.tasks`,
`pif.tasks.dlq` and both bindings, with unchanged arguments) on a schedule, not only on connect. While a declaration
fails (typically the exchange is not there yet) it logs a warning and retries with backoff,
`pif.messaging.topology-retry-min-ms` (5000) doubling to `topology-retry-max-ms` (60000). It logs one info line once all
of it is declared, then re-declares every `topology-refresh-ms` (60000). So the start order does not matter, and a
broker restart that keeps the connection up (EKS dev, 30 November 2026: every `pif.send-order` was unroutable until
pif-service restarted) heals within about a minute once Workflow Service is back.

## API

| Endpoint | |
|---|---|
| `GET /api/v1/orders?status=&page=&size=` | Order queue, newest first, with product and the number of blocking checks; `status` repeats or is comma-separated |
| `GET /api/v1/orders/{id}` | Original email; every field with source, mandatory and internal flags; underlyings with spot prices; clients with amounts; fee remarks; checks; history |
| `PUT /api/v1/orders/{id}/fields` | `{version, fields?, underlyings?, clients?, feeRemarks?}`: omitted parts are unchanged, lists are replaced, blank or null clears; 409 if the version moved on; 403 `NOT_ORDER_TR` unless the caller is the order's TR |
| `POST /api/v1/orders/{id}/preview` | The same body without `version`: renders the client PIFs and the desk email with the unsaved changes, using the Notification Service's current templates. Saves and sends nothing |
| `POST /api/v1/orders/{id}/submit` | `{version, templateVersions?}`; 422 while a blocking check fails; 409 `PREVIEW_OUTDATED` if a template changed since the preview; 403 `NOT_ORDER_TR` unless the caller is the order's TR. The template versions accepted here are the ones sent. There is no Return: the TR verifies their own order |
| `POST /api/v1/orders/{id}/case` | Retry creating the case when it failed at intake |
| `GET /api/v1/intake/rejections` | Emails set aside (automatic mail such as out-of-office replies and bounces, unknown sender, unauthenticated, wrong domain) |

PIF Review test uses `/api/pif-test/reviews/orders/{id}/preview` on the saved order. A complete preview supplies
an `approvalToken` covering the order version, rendered content, template versions and resolved recipients. Submit
requires that token and rejects a stale preview. The send task uses the recipient and template data saved with the
Submit decision. Deploy this service and its migration before the matching Workbench UI.

### Temporary PIF approval test (EKS dev only)

After PIF and Products Desk emails are queued, the EKS dev designer workflow completes non-EAM cases. For an EAM
case it sends `pif.send-eam-approval-request` with `pifOrderId` and `pifOrderVersion`. The worker requires the matching
case and process, a sent EAM order at that submitted version, `PIF_TEST_APPROVALS_ENABLED=true` and a valid
`PIF_TEST_RECIPIENT_OVERRIDE`. It queues one EAM and one request per client solely to the dev test inbox.
The published Notification Service template `pif.eam-approval-request` version 1 receives `orderReference` and
`approver` (`EAM` or `client`). The worker records `pifEamApprovalEmailOutcome=QUEUED` with the outbox commands and
reuses the result on retries for the same order version.

The workflow then waits at **Pending EAM or Client Approval** (`Activity_pifEitherApproval`). Either test page can
approve that one task as the assigned verifier (`PIF_TEST_VERIFIER_OVERRIDE`). The first approval wins and is the
only approval stored. Cases on previous publications still use `Activity_pifEamApproval` or
`Activity_pifClientApproval`. Their task keys remain configurable alongside `PIF_WORKFLOW_EITHER_APPROVAL_TASK_KEY`.

The approval endpoints return 404 when `PIF_TEST_APPROVALS_ENABLED` is off. UAT and production refuse that flag at
startup. The endpoints use the review test role gate. `{kind}` accepts `eam` or `client` and gives 400
`INVALID_APPROVAL_KIND` for another value. Approval itself sends no email.

| Endpoint | |
|---|---|
| `GET /api/pif-test/approvals/{kind}/pending` | Returns `{"kind", "pending"}`. The `pending` object has `{orderId, reference, caseNumber, clientNames, sentAt, version}`, or is null. Workflow Service confirms the task is open. The lookup checks the 20 most recent unapproved orders on the shared route first, then up to 20 legacy candidates for that party. Returns 502 `WORKFLOW_UNAVAILABLE` if the lookup fails. |
| `POST /api/pif-test/approvals/{kind}/{orderId}/approve` | Completes the task with `pifApproval=APPROVED` as the caller's Workflow identity. Returns `{orderId, kind, approvedAt, approvedBy, workflow}` with outcome `COMPLETED` or `ALREADY_COMPLETED`. The service stores the approval, decision and audit in one transaction before delivery. A client approval also sets `client_accepted_at`. Returns 404 `ORDER_NOT_FOUND`, 409 `ORDER_NOT_SENT` or `NOT_PENDING_APPROVAL`, 403 `APPROVAL_NOT_GRANTED`, or 502 `WORKFLOW_UNAVAILABLE` or `WORKFLOW_NOT_UPDATED`. Repeat the same request after `WORKFLOW_NOT_UPDATED` to deliver the stored decision. |

### Temporary PIF batch test

For the Workbench's PIF Batch Test page (`mfe-pif-batch-test`, superadmin). Off unless `PIF_BATCH_TEST_ENABLED=true`
(and `PIF_BEDROCK_ENABLED=true` to run anything); EKS dev only. Package `bedrocktest`, tables `batch_test_run` and
`batch_test_email` (`V2__batch_test.sql`), and `batch_test_prompt` for edited prompts (`V5__batch_test_prompt.sql`).
Each email keeps the Converse request exactly as sent (`request`, `V6__batch_test_request.sql`; `TestExtractor.SentRequest`:
model, max tokens, the system prompt and contract up to the cache point, the tagged email) and, when a reply was
refused, that reply as its raw output. The paste test returns the same request, also with a failed extraction.

| Endpoint | |
|---|---|
| `GET /api/pif-batch-test/config` | Models, the saved prompt (`prompt`) and its maximum length, the fields, upload limits, and `instructions`: the saved prompt and contract (who saved them, when, their version) and the built-in texts |
| `PUT /api/pif-batch-test/instructions/{prompt\|contract}` | Body `{"text": "...", "basedOn": "<version or null>"}`. Saves the prompt or contract as the default for both test pages (also at `PUT /api/pif-test/instructions/...`); `basedOn` is the version the editor loaded, and a newer save since is `409 INSTRUCTION_CHANGED` |
| `POST /api/pif-batch-test/prompts` | Body `{"prompt": "...", "contract": "..." or null}`, each at most 20,000 characters. Stages an edited prompt, and an edited contract if any (null: the saved one), for the caller's next upload and returns its `id`; staged prompts older than a day are pruned |
| `POST /api/pif-batch-test/runs?fileName=&model=&promptId=&thinking=&effort=` | Body: the raw `.zip` (`Content-Type: application/zip`, at most 50 MB, 500 files). Every `.eml` and Outlook `.msg` is stored with its text body (attachments by name only); other files are listed as skipped. `promptId` names a prompt the same caller staged (otherwise the saved prompt and contract); the run keeps the prompt and contract it used. `thinking` (`adaptive` or `disabled`) and `effort` (`low`, `medium`, `high`, `xhigh`, `max`) are optional; blank leaves them to the model (Claude Sonnet 5: adaptive thinking at high effort), and the run keeps them (`V8__batch_test_reasoning.sql`). Returns the run; extraction happens in the background |
| `GET /api/pif-batch-test/runs` | The latest 50 runs with counts: waiting, extracted, failed, skipped, with missing info, tokens |
| `GET /api/pif-batch-test/runs/{id}` | A run and its emails, each with status, clients found and missing-field count |
| `GET /api/pif-batch-test/emails/{id}` | One email: content, attachments, the extracted JSON array (one object per client, `missing` lists the null fields), warnings, the raw reply, tokens, or the error |
| `POST /api/pif-batch-test/runs/{id}/retry` | Puts the run's failed emails back in the queue |
| `DELETE /api/pif-batch-test/runs/{id}` | Deletes the run with its stored emails and results |

`BatchTestRunner` claims PENDING emails with `FOR UPDATE SKIP LOCKED` (safe on every replica) and starts their Bedrock
calls on the async client (Netty), so no thread waits for Bedrock: at most `PIF_BATCH_TEST_CONCURRENCY` (default 3)
calls are in flight per replica, and a small executor stores each reply in a short transaction. A claim holds a 5-minute
lease; an email whose replica stopped is claimed again (up to 3 times), and only the current claim can store a result.
Every call of a run sends the run's prompt and contract: the saved ones (`Instructions`, table `bedrock_test_instruction`,
`V7__bedrock_test_instructions.sql`; the built-in `TestExtractor.DEFAULT_PROMPT` and `builtInContract()` until one is
saved) or the uploader's staged edits, with the run's thinking and effort when chosen (sent as Converse
`additionalModelRequestFields`: `thinking.type` and `output_config.effort`; thinking is billed as output tokens). Saves are append-only, so earlier versions stay in the table. The contract only
instructs the model: replies are still held to `TestFields` in code. The stored emails are the business's sample orders: delete a run when it is no longer
needed.

Only the Workbench gateway may call `/api/**`: it sends the shared feature-service key in `X-Workbench-Service-Key`
and the verified user in `X-Workbench-Identity`, from which the actor is taken. Locally, set
`PIF_GATEWAY_REQUIRED=false` and name the user in `X-Actor` (required). Swagger: http://localhost:8083/swagger-ui.html.

## Run locally

Prerequisites: Java 21, Maven 3.9, Docker, Node 18+. Start, in order:

```powershell
Push-Location ..\notification_email_service
docker compose up --build -d    # RabbitMQ, Mailpit, Notification
Pop-Location
Push-Location ..\flowable_engine
docker compose up --build -d    # Workflow Service, Case API
Pop-Location
docker compose up -d            # pif-service's PostgreSQL
node scripts/seed-local.mjs    # templates, desk group, pif_order workflow, PIF_ORDER request type
```

The seed keeps an existing published `pif_order` version. Publish BPMN changes separately with a Workflow Service authoring session.

Then run the service (port 8083) against them:

```powershell
$env:PIF_MAILBOX_PROVIDER = "MAILPIT"
$env:PIF_REQUIRE_AUTHENTICATED_SENDER = "false"   # Mailpit adds no Authentication-Results header
$env:PIF_GATEWAY_REQUIRED = "false"               # no gateway locally: send X-Actor with each API call
mvn -B -ntp spring-boot:run
```

On Windows machines where the JVM cannot open Unix-domain sockets (Tomcat fails with "Unable to establish loopback
connection"), run it as a container on the notification network instead:

```powershell
mvn -B -ntp verify; docker build -t pif-service:local .
docker run --rm -d --name pif-service --network notification_default -p 8083:8083 `
  --add-host host.docker.internal:host-gateway `
  -e DB_URL=jdbc:postgresql://host.docker.internal:5435/pif -e RABBITMQ_HOST=rabbitmq `
  -e MAILPIT_URL=http://mailpit:8025 -e PIF_MAILBOX_PROVIDER=MAILPIT -e PIF_REQUIRE_AUTHENTICATED_SENDER=false -e PIF_GATEWAY_REQUIRED=false `
  -e CASE_API_URL=http://host.docker.internal:8081 -e WORKFLOW_SERVICE_URL=http://host.docker.internal:8080 `
  pif-service:local
```

Workflow Service must be started before pif-service: it declares the `workflow.tasks` exchange that this service's
queue binds to.

Try it: `node scripts/send-test-order.mjs` puts a synthetic order from TR `marcus.tan@example.com` in the order
mailbox. Within 10 seconds `GET /api/v1/orders` lists it with a `PIF-` case number. Submit it with its version;
Mailpit (http://localhost:8025) then shows the client PIF email to `lim.weijie@example.com` and the order email to
the Products Desk group. `send-test-order.mjs missing` leaves out the coupon (Submit is blocked until it is filled
in), and `send-test-order.mjs stranger` sends from an unregistered address (listed under `/intake/rejections`).

The local register is [`src/main/resources/register/local-register.json`](src/main/resources/register/local-register.json):
synthetic TRs and clients only. Never commit real client data or the sample `.msg` order emails.

A mailbox order's TR name (`trName`, used in the templates) is the register name, else the sender's Entra display name
(`pif.sender-directory`), else the email only when Entra is disabled; an unavailable Entra lookup makes the order wait
and retry. `trEmail` keeps the address.

Client names and emails for mailbox orders and client edits come from `pif.client-contacts`:
`PIF_CLIENT_CONTACTS_PROVIDER=LOCAL` (default) reads this register; `CLIENT360` calls client360_service
`GET /internal/accounts/{accountNumber}/contact` at `CLIENT360_SERVICE_URL`, authenticated with a feature protocol v2
assertion (`X-Workbench-Feature-Authorization`) that pif-service signs itself (`common/FeatureSigner`). This is its
only outbound feature permission. It needs `FEATURE_SERVICE_ID=pif-service` and `FEATURE_SIGNING_KEY_FILE` (a private
P-256 JWK; in EKS dev the Secret `pif-service-feature-signing`, key `signing.jwk`, mounted by the chart only for
`CLIENT360`). The portal still trusts only the gateway's key (`FEATURE_TRUST_FILE`) and never accepts a
pif-service-signed assertion. A missing or invalid key, like any failed lookup, is "directory unavailable" (the mailbox
order waits and retries; an edit answers 503), never "no such client". TR lookups, the Mailpit poller and the manual
runner keep using the register.

### Behind the Gateway (local kind stack)

When pif-service runs as a container behind the local kind Gateway (TR/EAM portals, workflow commands, PIF test
pages), it needs the settings `deployment/dev.yaml` and `deployment/chart` give EKS dev. Missing ones fail quietly:

- `PIF_WORKFLOW_VERIFY_TASK_KEY` must equal the TR task id in the published PIF BPMN (`Activity_0iy81ie`). The default
  `verifyOrder` makes every TR submit fail with "This case changed" (`TASK_NOT_WAITING`).
- `NOTIFICATION_SERVICE_URL` (for example `http://notification:8082`), and the Notification Service must hold the
  `pif.client-confirmation` and `pif.order-desk` templates and the `pif.products-desk` recipient group. Otherwise
  preview reports "could not be reached" and submit is refused.
- `PIF_ENTRA_SENDER_CHECK_ENABLED=true` needs `PIF_ENTRA_TENANT_ID`, or case start fails with "Configure the workflow
  verifier's Entra tenant".
- `/api/pif-test/**` reaches pif-service over the legacy key channel: the Gateway's `PIF_SERVICE_KEY_FILE` and this
  service's `FEATURE_SERVICE_KEY_FILE` must hold the same key. The Gateway signs the user proof on that route.
- The service-auth workload token (`SERVICE_AUTH_WORKLOAD_TOKEN_FILE`) is a 24-hour bound token; renew it when Entra
  or Case API calls start failing with "Unavailable".
- `PIF_PORTAL_WORKFLOW_COMMANDS_ENABLED=true` enables TR submit and return; the PIF test pages also need
  `PIF_BEDROCK_TEST_ENABLED` and `PIF_TEST_APPROVALS_ENABLED`, and only the roles in `PIF_BEDROCKTEST_ALLOWEDROLES`
  (default `superadmin`) may use them.

### Feature signing key and the shared trust registry (once per namespace)

pif-service is a required member of the shared feature trust registry, ConfigMap `workbench-feature-trust`
(`trust.json`). Gateway, Client 360, Master Search, Inhouse Systems and export require all six entries.
Client 360's account contact route is PIF's sole feature permission.
`deployment/provision-feature-signing.sh [namespace]` (kubectl and node; default namespace `dev`):

- creates Secret `pif-service-feature-signing` once; an existing Secret is kept, never rotated, and the private key is
  never printed;
- refuses, before writing anything, a `trust.json` that is not exactly the five peers (optionally plus `pif-service`)
  or whose entries are not distinct public P-256 keys;
- adds or replaces only the `pif-service` entry with the Secret's public key. The other entries, other data keys,
  labels and annotations stay as they are. It applies the ConfigMap only when the entry changes, so a rerun changes
  nothing;
- prints only the pif-service public key thumbprint.

`deployment/provision-feature-signing.test.sh` tests it against a fake kubectl. The five-entry input is supported
for migration; it is not a valid runtime registry for the six-entry builds. In the coordinated release window, run
the script before deploying any six-entry build. Older five-only peers can fail readiness if they initialize
credentials after the update. Release in this order: Client 360, Master Search,
Inhouse Systems and export, then the gateway and pif-service.

## Build and test

```powershell
mvn -B -ntp verify
```

Unit tests cover extraction, the sender check and email parsing; `PifFlowIntegrationTest` runs intake, review,
submit, the send/return task handling, duplicates and a foreign publisher against PostgreSQL and RabbitMQ in
Testcontainers (skipped without Docker); `DataAccessBoundaryTest` keeps SQL in `*Repository` classes.

## Deploy to EKS dev

Use `deployment/dev-deploy.json` for the image build and `deployment/chart` with `deployment/dev.yaml` for Helm.
`deployment/docker/pif-service.Dockerfile` copies the JAR produced by `mvn -B -ntp verify`. See the
[GitHub deployment inputs](../../README.md#eks-deployment) for Neusoft's AWS CodePipeline setup.

| Release | Service | Database on the shared dev RDS instance | Talks to |
|---|---|---|---|
| `pif-service` | `pif-service:8083` (2 replicas) | `pif` (schema `pif`) | `case-api`, `workflow-service`, RabbitMQ `notification-rabbitmq` as `pif-service`, Microsoft Graph for the order mailbox |

Nothing is exposed outside the cluster:
`kubectl --context 360-dev -n dev port-forward svc/pif-service 8083:8083`, then http://localhost:8083/swagger-ui.html.
API calls through that port-forward need the gateway's headers: `X-Workbench-Service-Key` (the `channel.key` of
Secret `workbench-feature-services`) and `X-Workbench-Identity` (base64url JSON with a `username`).

### First deploy, once

1. **Prerequisites deployed on `dev`:** `shared-services` (the notification release with its RabbitMQ and Mailpit)
   and `flowable-engine` with Workflow Service's `EXTERNAL_TASK` support and Case API's `RETURNED` status.
2. **RabbitMQ permissions on the dev broker.** The broker loads `definitions.json` from Secret
   `notification-dev-credentials`, which deploy.sh generated once, so the permissions from
   `services/notification_email_service/rabbitmq/definitions.json` (branch `feat/pif-rabbit-permissions`) must be applied by
   hand: now with `rabbitmqctl`, and in the Secret so they survive a broker restart.

   ```bash
   K="kubectl --context 360-dev -n dev"
   $K exec deploy/notification-rabbitmq -- rabbitmqctl set_permissions -p / pif-service \
     '^pif\..*$' '^(notification|workflow\.task-results|pif\..*)$' '^(pif\..*|workflow\.tasks)$'
   $K exec deploy/notification-rabbitmq -- rabbitmqctl set_permissions -p / workflow-service \
     '^workflow\..*$' '^(notification|workflow\..*)$' '^workflow\..*$'
   $K get secret notification-dev-credentials -o jsonpath='{.data.definitions\.json}' | base64 -d > defs.json
   node -e 'const f=require("fs"),d=JSON.parse(f.readFileSync("defs.json"));d.permissions=JSON.parse(f.readFileSync(process.argv[1])).permissions;f.writeFileSync("defs.json",JSON.stringify(d,null,2))' \
     ../notification_email_service/rabbitmq/definitions.json
   $K patch secret notification-dev-credentials -p "{\"data\":{\"definitions.json\":\"$(base64 -w0 defs.json)\"}}"
   rm defs.json   # it holds the users' password hashes
   ```
3. **Provision** the `pif` database, its restricted user, and the `pif-service-dev-credentials` Secret.
4. **Deploy** with the approved AWS CodePipeline release and verify `/actuator/health/readiness`.
5. **Seed** templates, the desk group, the `pif_order` workflow and the `PIF_ORDER` request type, through
   port-forwards (`svc/notification 8082`, `svc/workflow-service 8080`, `svc/case-api 8081`,
   `svc/notification-rabbitmq 15672`) and `node scripts/seed-local.mjs`, with `RABBITMQ_ADMIN_PASSWORD` from
   Secret `notification-dev-credentials` and `PIF_DESK_ADDRESS` set to the dev desk address.

Dev order intake uses [Microsoft Graph mailbox polling](#microsoft-graph-mailbox-intake).
To test with Mailpit locally, use `node scripts/send-test-order.mjs` as described in the local setup.

Every environment uses the same chart, `deployment/chart` (shared defaults in `chart/values.yaml`), with one values
file each: `deployment/dev.yaml`, `uat.yaml` and `prod.yaml`, all on EKS. UAT and production values not yet decided
are left as `<placeholder>`s.

## Known gaps

- If the service stops between storing an order and creating its case, the order stays `RECEIVED` with no case
  and no error; `POST /api/v1/orders/{id}/case` creates it. A case-creation timeout is ambiguous (the case may
  exist), as with Case API's own start retry.

## Not built yet

Review screen (`mfe-pif`) and its gateway route; the Graph app registration and mailbox (the code is built);
completing the Verify task
under the platform's session rules (still the legacy `X-Actor` call). Open business decisions: who verifies (defaults to the sending TR via the `verifier` variable),
retention periods, and which sender domains are accepted (`PIF_ALLOWED_SENDER_DOMAINS`).
