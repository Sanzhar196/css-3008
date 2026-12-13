package org.narxoz.parcel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.narxoz.tariff.DeliveryCharge;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "parcels")
public class ParcelEntity {
    @Id
    private UUID id;
    private String trackingNumber;
    private String externalTrackingNumber;
    private String marketplace;
    private String clientUsername;
    private String productName;
    @Column(precision = 10, scale = 3)
    private BigDecimal weightKg;
    private String origin;
    private String destination;
    private UUID currentFacilityId;
    private UUID destinationPickupPointId;
    @Enumerated(EnumType.STRING)
    private ParcelStatus status;
    private Instant createdAt;
    private Instant updatedAt;
    @Embedded
    private DeliveryCharge deliveryCharge;

    protected ParcelEntity() {}

    ParcelEntity(String clientUsername, String marketplace, String externalTrackingNumber) {
        this.id = UUID.randomUUID();
        this.trackingNumber = "PT-" + id.toString().replace("-", "").toUpperCase(Locale.ROOT);
        this.clientUsername = clientUsername;
        this.marketplace = marketplace;
        this.externalTrackingNumber = externalTrackingNumber;
        this.status = ParcelStatusPolicy.initialStatus();
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.updatedAt = createdAt;
    }

    void updateDetails(ParcelDetails details) {
        productName = details.productName();
        weightKg = details.weightKg();
        origin = details.origin();
        destination = details.destination();
        currentFacilityId = details.currentFacilityId();
        destinationPickupPointId = details.destinationPickupPointId();
        touch();
    }

    void transitionTo(ParcelStatus next, UUID facilityId) {
        status = next;
        currentFacilityId = facilityId;
        touch();
    }

    void finalizeDeliveryCharge(DeliveryCharge charge) {
        deliveryCharge = charge;
        touch();
    }

    public DeliveryCharge getDeliveryCharge() { return deliveryCharge; }

    private void touch() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (now.isAfter(updatedAt)) {
            updatedAt = now;
        }
    }

    public UUID getId() { return id; }
    public String getTrackingNumber() { return trackingNumber; }
    public String getExternalTrackingNumber() { return externalTrackingNumber; }
    public String getMarketplace() { return marketplace; }
    public String getClientUsername() { return clientUsername; }
    public String getProductName() { return productName; }
    public BigDecimal getWeightKg() { return weightKg; }
    public String getOrigin() { return origin; }
    public String getDestination() { return destination; }
    public UUID getCurrentFacilityId() { return currentFacilityId; }
    public UUID getDestinationPickupPointId() { return destinationPickupPointId; }
    public ParcelStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
