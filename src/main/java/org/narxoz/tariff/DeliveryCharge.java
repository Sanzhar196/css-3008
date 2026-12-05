package org.narxoz.tariff;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.narxoz.tariff.Tariff.TariffView;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Embeddable
public record DeliveryCharge(
        @Column(name = "charge_tariff_id") UUID tariffId,
        @Column(name = "charge_tariff_name") String tariffName,
        @Column(name = "charge_origin_country") String originCountry,
        @Column(name = "charge_destination_country") String destinationCountry,
        @Column(name = "charge_price_per_kg", precision = 12, scale = 2) BigDecimal pricePerKg,
        @Column(name = "charge_minimum", precision = 12, scale = 2) BigDecimal minimumCharge,
        @Column(name = "charge_weight_kg", precision = 10, scale = 3) BigDecimal weightKg,
        @Column(name = "charge_currency") String currency,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @Column(name = "charge_amount", precision = 20, scale = 2) BigDecimal amount,
        @Column(name = "charge_finalized_at") Instant finalizedAt) {

    static DeliveryCharge priced(TariffView tariff, BigDecimal weightKg, Instant finalizedAt) {
        return new DeliveryCharge(tariff.id(), tariff.name(), tariff.route().originCountry(), tariff.route().destinationCountry(),
                tariff.pricePerKg(), tariff.minimumCharge(), weightKg, tariff.currency(),
                DeliveryPriceCalculator.calculate(weightKg, tariff.pricePerKg(), tariff.minimumCharge()), finalizedAt);
    }

    public boolean matches(DeliveryRoute route) {
        return originCountry.equals(route.originCountry()) && destinationCountry.equals(route.destinationCountry());
    }
}
