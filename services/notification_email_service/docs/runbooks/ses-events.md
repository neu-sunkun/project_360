# SES delivery tracking: configuration set → SNS → SQS (EKS dev)

SES accepts an email (`status = SENT`) long before it is delivered or bounces. To record what happened next, the SES
configuration set publishes events to an SNS topic in the SES account, SNS delivers them to an SQS queue in the dev
account, and `SesEventPoller` in every notification replica reads the queue and records each event against its
delivery (`notification_delivery.outcome`, history in `notification_delivery_event`). Nothing calls into the
cluster: the pods only poll SQS.

```
SES (381492049084) ─ configuration set notification-dev ─► SNS notification-ses-events (381492049084)
      ─► SQS notification-ses-events (dev account, DLQ notification-ses-events-dlq) ◄─ poll ─ notification pods
```

Done once by hand, in this order. The names are this repository's proposals; agree them with the account owners
first. `<ACCOUNT_ID>` is the dev account (the ECR registry's account); fill it into the policy files before use. Run
each part with credentials for the account it names. Region `ap-southeast-1` throughout.

## 0. Network: the pods must reach SQS

The dev VPC has no direct internet egress. Check that `sqs.ap-southeast-1.amazonaws.com` is reachable from the
cluster the way the SES and STS endpoints already are: a VPC interface endpoint (`com.amazonaws.ap-southeast-1.sqs`)
or the NAT path they use. NetworkPolicies are managed outside this repository: where the cluster enforces egress
policy, the notification pod needs an egress rule for the same host.

## 1. Dev account: the queues

```sh
aws sqs create-queue --queue-name notification-ses-events-dlq \
  --attributes MessageRetentionPeriod=1209600,SqsManagedSseEnabled=true
DLQ_ARN=arn:aws:sqs:ap-southeast-1:<ACCOUNT_ID>:notification-ses-events-dlq

aws sqs create-queue --queue-name notification-ses-events --attributes "{
  \"MessageRetentionPeriod\": \"1209600\",
  \"VisibilityTimeout\": \"60\",
  \"ReceiveMessageWaitTimeSeconds\": \"20\",
  \"SqsManagedSseEnabled\": \"true\",
  \"RedrivePolicy\": \"{\\\"deadLetterTargetArn\\\":\\\"$DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"
}"
QUEUE_URL=https://sqs.ap-southeast-1.amazonaws.com/<ACCOUNT_ID>/notification-ses-events

# Only the SES account's topic may send to it: deployment/iam/dev-ses-events-queue-policy.json
aws sqs set-queue-attributes --queue-url "$QUEUE_URL" \
  --attributes Policy="$(jq -c . deployment/iam/dev-ses-events-queue-policy.json)"
```

Standard queues: SES does not support FIFO SNS topics, and duplicates are handled by the unique event key. SSE-SQS
needs no key policy; with a customer-managed KMS key instead, its policy must let `sns.amazonaws.com` use it.

## 2. Dev account: the pod's role may read the queue

`deployment/iam/dev-ses-policy.json` now also grants `sqs:ReceiveMessage`, `DeleteMessage`,
`ChangeMessageVisibility` and `GetQueueAttributes` on that queue. Update the inline policy of
`aws_ses_role` (the pod's role in the dev account; its inline policy is `aws_ses_rolePolicy`) with it.

## 3. SES account (381492049084): configuration set and topic

```sh
aws sesv2 create-configuration-set --configuration-set-name notification-dev
aws sns create-topic --name notification-ses-events
TOPIC_ARN=arn:aws:sns:ap-southeast-1:381492049084:notification-ses-events

# SES may publish this configuration set's events; the dev account may subscribe its queue:
# deployment/iam/dev-ses-events-topic-policy.json
aws sns set-topic-attributes --topic-arn "$TOPIC_ARN" --attribute-name Policy \
  --attribute-value "$(jq -c . deployment/iam/dev-ses-events-topic-policy.json)"

aws sesv2 create-configuration-set-event-destination --configuration-set-name notification-dev \
  --event-destination-name to-sqs --event-destination "{
    \"Enabled\": true,
    \"MatchingEventTypes\": [\"DELIVERY\", \"BOUNCE\", \"COMPLAINT\", \"DELIVERY_DELAY\", \"REJECT\"],
    \"SnsDestination\": {\"TopicArn\": \"$TOPIC_ARN\"}
  }"
```

**`aws_ses_role` (SES account) must be allowed to send with the configuration set.** The service sends as that role; once
`SES_CONFIGURATION_SET` is set, `ses:SendEmail` is also authorised against
`arn:aws:ses:ap-southeast-1:381492049084:configuration-set/notification-dev`. If the role's policy names only the
identity, every send then fails with `AccessDenied`, so check its `Resource` list first.

## 4. Dev account: subscribe the queue

The queue owner subscribes, so no confirmation step is needed. Raw message delivery puts the SES event JSON itself
in the queue (the service also reads the SNS envelope if it is left off).

```sh
aws sns subscribe --topic-arn "$TOPIC_ARN" --protocol sqs \
  --notification-endpoint arn:aws:sqs:ap-southeast-1:<ACCOUNT_ID>:notification-ses-events \
  --attributes RawMessageDelivery=true
```

## 5. Turn it on

In `deployment/dev.yaml`, uncomment `SES_CONFIGURATION_SET` and `SES_EVENTS_QUEUE_URL`, then deploy. On startup the
log says `Polling SES events from …`.

## Check it

1. Send one notification to `success@simulator.amazonses.com` and one to `bounce@simulator.amazonses.com` (add both
   to `DELIVERY_ALLOWLIST` for the test). SES's mailbox simulator answers with a delivery and a hard bounce, works in
   the SES sandbox, and does not affect the account's reputation.
2. `GET /api/v1/notifications/{id}`: within a minute the deliveries show `outcome` `DELIVERED` and `BOUNCED`
   (`outcomeDetail` has the bounce type and SES's diagnostic).
3. `aws sqs get-queue-attributes --queue-url "$QUEUE_URL" --attribute-names ApproximateNumberOfMessages`: back to 0.

## Operating it

- **Dead-letter queue:** a message lands there after 5 receives: unreadable, or for a message ID no delivery has
  (sent by something else with this configuration set, or the send was never recorded). Alarm on its depth above 0.
  Fix the cause, then redrive it (`aws sqs start-message-move-task --source-arn "$DLQ_ARN"`); recording again is
  safe.
- **Silent pipeline:** every `SENT` delivery should get an outcome within minutes. Many with none after an hour means
  the events stopped (configuration set, topic policy, subscription or role); check SNS
  `NumberOfNotificationsFailed` and the queue's oldest message age.
- **Duplicates and order:** each event has a unique key (bounce/complaint `feedbackId`, else message ID + type +
  recipient + timestamp), and the outcome only moves up `DELAYED < DELIVERED < BOUNCED/REJECTED < COMPLAINED`, so
  redelivered or out-of-order events change nothing.
