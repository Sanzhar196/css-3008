package org.narxoz.parcel;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record ParcelDetails(
        @Size(max = 200) String productName,
        @DecimalMin(value = "0", inclusive = false) @Digits(integer = 7, fraction = 3) BigDecimal weightKg,
        @Size(max = 120) String origin,
        @Size(max = 120) String destination,
        UUID currentFacilityId,
        UUID destinationPickupPointId
) {
    public ParcelDetails {
        productName = clean(productName);
        origin = clean(origin);
        destination = clean(destination);
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
