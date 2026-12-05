package org.narxoz.parcel;

import org.narxoz.tariff.DeliveryCharge;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ParcelResponse(
        UUID id, String trackingNumber, String externalTrackingNumber, String marketplace,
        String clientUsername, String productName, BigDecimal weightKg, String origin, String destination,
        UUID currentFacilityId, UUID destinationPickupPointId, ParcelStatus status,
        Instant createdAt, Instant updatedAt, DeliveryCharge deliveryCharge
) {
    static ParcelResponse from(ParcelEntity parcel) {
        return new ParcelResponse(parcel.getId(), parcel.getTrackingNumber(), parcel.getExternalTrackingNumber(),
                parcel.getMarketplace(), parcel.getClientUsername(), parcel.getProductName(), parcel.getWeightKg(),
                parcel.getOrigin(), parcel.getDestination(), parcel.getCurrentFacilityId(),
                parcel.getDestinationPickupPointId(), parcel.getStatus(), parcel.getCreatedAt(), parcel.getUpdatedAt(), parcel.getDeliveryCharge());
    }
}
