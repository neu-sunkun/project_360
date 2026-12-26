# Shared service tooling

The [service directory](../README.md) lists each application. This folder contains shared build and deployment tools.

- [Deployment checks](deployment/) verify required Secrets and feature service trust. See the [EKS setup guide](EKS-SETUP.md).
- [Batch export](batch-export/) formats scheduled deliveries for database jobs.
- [Notifications](notifications/) contains the optional Maven build for both notification services and the local inbox broker. From this directory, run `mvn -B -ntp -f notifications/pom.xml verify` with the documented test fixtures.

For application builds, use [Email](../notification_email_service/), [Inbox](../notification_inbox_service/), [Export](../export_service/), [Entra](../entra_service/) or [Mailbox Intake](../mailbox_intake_service/).
