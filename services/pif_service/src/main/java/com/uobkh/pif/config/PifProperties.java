package com.uobkh.pif.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/** Service configuration. Every instance polls the mailbox, serves the review API and handles workflow tasks. */
@ConfigurationProperties("pif")
public record PifProperties(
        @DefaultValue Intake intake,
        @DefaultValue Register register,
        @DefaultValue Validation validation,
        @DefaultValue Workflow workflow,
        @DefaultValue Sending sending,
        @DefaultValue Notification notification,
        @DefaultValue Messaging messaging,
        @DefaultValue Gateway gateway
) {
    /** Who may call /api/**: see common/GatewayAuthentication. Off only for local development. */
    public record Gateway(
            @DefaultValue("true") boolean required,
            // The shared feature-service channel.key the gateway sends in X-Workbench-Service-Key.
            @DefaultValue("") String keyFile
    ) { }

    /** The Notification Service's HTTP API, read for templates and recipient groups (preview and Submit). */
    public record Notification(
            @DefaultValue("http://localhost:8082") String url,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("10s") Duration readTimeout
    ) { }

    public enum MailboxProvider { MAILPIT, GRAPH, NONE }

    public enum RegisterProvider { LOCAL }

    public record Intake(
            // The order mailbox TRs write to. Only mail addressed to it is read.
            @DefaultValue("pif-orders@example.com") String mailboxAddress,
            @DefaultValue("NONE") MailboxProvider provider,
            @DefaultValue("http://localhost:8025") String mailpitUrl,
            @DefaultValue("10000") long pollIntervalMs,
            @DefaultValue("20") int batchSize,
            // Require dmarc=pass, aligned with the From domain, in the topmost Authentication-Results header (the one
            // the receiving mail server added). Mailpit adds none, so off locally and in EKS dev.
            @DefaultValue("true") boolean requireAuthenticatedSender,
            // Sender domains accepted before the TR register is consulted. Empty accepts any domain.
            @DefaultValue List<String> allowedSenderDomains,
            // authserv-ids of the receiving mail server(s). When set, the topmost header must name one of them.
            // Exchange Online writes no authserv-id, so leave empty for a Microsoft 365 mailbox.
            @DefaultValue List<String> trustedAuthenticationServers
    ) { }

    public record Register(
            @DefaultValue("LOCAL") RegisterProvider provider,
            @DefaultValue("classpath:register/local-register.json") String localFile
    ) { }

    public record Validation(
            // Fields that must have a value before Submit.
            @DefaultValue({"issuer", "product", "currency", "tenor", "strike", "coupon"}) List<String> mandatoryFields
    ) { }

    public record Workflow(
            @DefaultValue("http://localhost:8081") String caseApiUrl,
            @DefaultValue("http://localhost:8080") String workflowServiceUrl,
            @DefaultValue("PIF_ORDER") String requestType,
            // The BPMN id of the Verify user task in the PIF workflow.
            @DefaultValue("verifyOrder") String verifyTaskKey,
            // The TR's correction after a Return, completed by the first saved edit of the returned order.
            @DefaultValue("correctOrder") String correctTaskKey,
            // PIF ops' decision after the send / the return notice timed out in the workflow.
            @DefaultValue("resolveSendTimeout") String sendTimeoutTaskKey,
            @DefaultValue("resolveReturnTimeout") String returnTimeoutTaskKey,
            // Shared EAM approval task, plus the earlier separate tasks for already-running EKS dev workflows.
            @DefaultValue("Activity_pifEitherApproval") String eitherApprovalTaskKey,
            @DefaultValue("Activity_pifEamApproval") String eamApprovalTaskKey,
            @DefaultValue("Activity_pifClientApproval") String clientApprovalTaskKey,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("15s") Duration readTimeout
    ) { }

    public record Sending(
            @DefaultValue("pif.client-confirmation") String clientTemplate,
            @DefaultValue("pif.order-desk") String deskTemplate,
            @DefaultValue("pif.order-returned") String returnTemplate,
            // Notification Service recipient group holding the Products Desk address(es).
            @DefaultValue("pif.products-desk") String deskGroup
    ) { }

    public record Messaging(
            // The only RabbitMQ user whose task requests are accepted (broker-validated user_id).
            @DefaultValue("workflow-service") String taskProducer,
            @DefaultValue("workflow.tasks") String taskExchange,
            @DefaultValue("pif.tasks") String taskQueue,
            @DefaultValue("pif.#") String taskBinding,
            @DefaultValue("pif.tasks.dlx") String deadLetterExchange,
            @DefaultValue("pif.tasks.dlq") String deadLetterQueue,
            @DefaultValue("workflow.task-results") String resultExchange,
            @DefaultValue("workflow.task-result.v1") String resultRoutingKey,
            @DefaultValue("notification") String notificationExchange,
            @DefaultValue("notification.send.v1") String notificationRoutingKey,
            @DefaultValue("1000") long outboxPollIntervalMs,
            @DefaultValue("20") int outboxBatchSize,
            @DefaultValue("10") int outboxMaxAttempts,
            @DefaultValue("10s") Duration confirmTimeout
    ) { }
}
