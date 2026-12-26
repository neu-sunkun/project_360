package com.uobkh.notification.intake;

import com.uobkh.notification.intake.NotificationDtos.AcceptResult;
import com.uobkh.notification.intake.NotificationDtos.DeliveryPageResponse;
import com.uobkh.notification.intake.NotificationDtos.DeliveryResponse;
import com.uobkh.notification.intake.NotificationDtos.IntakeChannel;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import com.uobkh.notification.intake.NotificationDtos.NotificationResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1")
public class NotificationController {
    private final NotificationOutcomeService outcomes;
    private final NotificationIntakeService intake;
    private final NotificationQueryService queries;
    private final NotificationRecoveryAuthorization recovery;

    public NotificationController(NotificationIntakeService intake, NotificationQueryService queries, NotificationOutcomeService outcomes,
                                  NotificationRecoveryAuthorization recovery) {
        this.recovery=recovery;
        this.outcomes = outcomes;
        this.intake = intake;
        this.queries = queries;
    }

    @PostMapping("/notifications/outcomes")
    public java.util.List<NotificationOutcomeService.Outcome> outcomes(@jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody OutcomeRequest request) {
        return outcomes.get(request.notificationIds());
    }

    public record OutcomeRequest(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max=100)
            java.util.List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=100) String> notificationIds) { }

    /** 202 when accepted for delivery; 200 when the same command was already accepted (idempotent retry). */
    @PostMapping("/notifications")
    public ResponseEntity<NotificationResponse> send(@Valid @RequestBody NotificationCommand command,
                                                     @RequestHeader(value = "X-Actor", defaultValue = "local-user") String actor) {
        AcceptResult result = intake.accept(command, IntakeChannel.HTTP, actor);
        return ResponseEntity.status(result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(result.notification());
    }

    @GetMapping("/notifications/{notificationId}")
    public NotificationResponse get(@PathVariable String notificationId) {
        return queries.get(notificationId);
    }

    @GetMapping("/deliveries")
    public DeliveryPageResponse deliveries(
            @RequestHeader(value = "X-Notification-Recovery-Key", required = false) String key,
            @RequestHeader(value = "X-User-Roles", required = false) String roles,
            @RequestParam(required = false) @Pattern(regexp = "PENDING|SENDING|SENT|FAILED|SUPPRESSED") String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        recovery.requireDeliveryList(key, roles);
        return queries.deliveries(status, page, size);
    }

    @PostMapping("/deliveries/{deliveryId}/retry")
    public DeliveryResponse retry(@PathVariable long deliveryId,
                                  @RequestHeader(value="X-Notification-Recovery-Key",required=false) String key,
                                  @RequestHeader(value="X-Notification-DLQ-Key",required=false) String legacyKey,
                                  @RequestHeader(value="X-User-Roles",required=false) String roles,
                                  @RequestHeader(value="X-User-Name",defaultValue="supervisor") String actor) {
        // Retain the old server header for SMTP clients during independent gateway rollouts/rollback.
        recovery.require(key != null ? key : legacyKey,roles);
        return queries.retry(deliveryId, actor);
    }
}
