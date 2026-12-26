package com.uobkh.notification.intake;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.intake.NotificationDtos.DeliveryPageResponse;
import com.uobkh.notification.intake.NotificationDtos.DeliveryResponse;
import com.uobkh.notification.intake.NotificationDtos.NotificationResponse;
import com.uobkh.notification.intake.NotificationRepository.StoredNotification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;

/** Send-log reads and the operator action that re-queues a failed delivery. */
@Service
public class NotificationQueryService {
    private final NotificationRepository repository;
    private final ConfigurationAuditRepository audit;
    private final Clock clock;

    public NotificationQueryService(NotificationRepository repository, ConfigurationAuditRepository audit, Clock clock) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public NotificationResponse get(String notificationId) {
        StoredNotification notification = repository.findNotification(notificationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND",
                        "Notification " + notificationId + " was not found"));
        List<DeliveryResponse> deliveries = repository.findDeliveries(notification.ref());
        return new NotificationResponse(notification.notificationId(),
                NotificationStatus.of(deliveries.stream().map(DeliveryResponse::status).toList()),
                notification.templateKey(), notification.templateVersion(), notification.intakeChannel(),
                notification.correlation(), notification.createdBy(), notification.createdAt(), deliveries);
    }

    @Transactional(readOnly = true)
    public DeliveryPageResponse deliveries(String status, int page, int size) {
        long total = repository.countDeliveries(status);
        List<DeliveryResponse> items = repository.findDeliveryPage(status, size, (long) page * size);
        return new DeliveryPageResponse(items, page, size, total);
    }

    /** Re-queues a delivery that exhausted its attempts, with a fresh attempt budget. */
    @Transactional
    public DeliveryResponse retry(long deliveryId, String actor) {
        boolean requeued = repository.requeueFailed(deliveryId, clock.instant());
        DeliveryResponse delivery = repository.findDelivery(deliveryId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND",
                        "Delivery " + deliveryId + " was not found"));
        if (!requeued) {
            throw new ApiException(HttpStatus.CONFLICT, "DELIVERY_NOT_FAILED",
                    "Only FAILED deliveries can be retried; delivery " + deliveryId + " is " + delivery.status());
        }
        audit.record("DELIVERY", String.valueOf(deliveryId), "RETRY_REQUESTED", actor,
                Map.of("notificationId", delivery.notificationId()));
        return delivery;
    }
}
