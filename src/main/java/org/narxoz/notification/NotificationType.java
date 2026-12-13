package org.narxoz.notification;

public enum NotificationType {
    PARCEL_REGISTERED("parcel.registered"),
    PARCEL_STATUS_CHANGED("parcel.status.changed"),
    PARCEL_READY_FOR_PICKUP("parcel.readyForPickup"),
    PARCEL_DELIVERED("parcel.delivered"),
    PARCEL_CANCELLED("parcel.cancelled"),
    DELIVERY_PRICE_FINALIZED("parcel.deliveryPrice.finalized");

    private final String messageKey;

    NotificationType(String messageKey) {
        this.messageKey = messageKey;
    }

    String messageKey() {
        return messageKey;
    }
}
