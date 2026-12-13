package org.narxoz.notification;

import org.narxoz.parcel.ParcelStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {
    private final NotificationRepository notifications;

    public NotificationService(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void parcelEvent(String recipient, UUID parcelId, String tracking, long eventId,
                            ParcelStatus status, Instant createdAt) {
        NotificationType type = switch (status) {
            case REGISTERED -> NotificationType.PARCEL_REGISTERED;
            case READY_FOR_PICKUP -> NotificationType.PARCEL_READY_FOR_PICKUP;
            case DELIVERED -> NotificationType.PARCEL_DELIVERED;
            case CANCELLED -> NotificationType.PARCEL_CANCELLED;
            default -> NotificationType.PARCEL_STATUS_CHANGED;
        };
        notifications.insert(recipient, parcelId, type, Map.of("trackingNumber", tracking, "status", status.name()),
                createdAt, "parcel-event:" + eventId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deliveryPriceFinalized(String recipient, UUID parcelId, String tracking,
                                       BigDecimal amount, String currency, Instant createdAt) {
        notifications.insert(recipient, parcelId, NotificationType.DELIVERY_PRICE_FINALIZED,
                Map.of("trackingNumber", tracking, "amount", amount.toPlainString(), "currency", currency),
                createdAt, "price-finalized:" + parcelId);
    }

    @Transactional(readOnly = true)
    public Page list(Authentication auth, int page, int size) {
        long offset = (long) page * size;
        if (page < 0 || size < 1 || size > 100 || offset > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid notification page or size");
        }
        var rows = notifications.list(auth.getName(), (int) offset, size + 1);
        return new Page(rows.stream().limit(size).map(NotificationEntity::toItem).toList(),
                page, size, rows.size() > size);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Authentication auth) {
        return notifications.unreadCount(auth.getName());
    }

    @Transactional
    public void markRead(Authentication auth, UUID id) {
        if (!notifications.markRead(auth.getName(), id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "notification not found");
        }
    }

    @Transactional
    public void markAllRead(Authentication auth) {
        notifications.markAllRead(auth.getName());
    }

    public record Item(UUID id, UUID parcelId, NotificationType type, String messageKey, Map<String, String> messageParams,
                       boolean read, Instant createdAt, Instant readAt) {}

    public record Page(List<Item> items, int page, int size, boolean hasNext) {}
}
