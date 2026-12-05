package org.narxoz.tariff;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class DeliveryPriceCalculator {
    private DeliveryPriceCalculator() {}

    public static BigDecimal calculate(BigDecimal weightKg, BigDecimal pricePerKg, BigDecimal minimumCharge) {
        if (weightKg.signum() <= 0 || pricePerKg.signum() <= 0 || minimumCharge.signum() < 0) {
            throw new IllegalArgumentException("weight and rate must be positive and the minimum must be non-negative");
        }
        return weightKg.multiply(pricePerKg).max(minimumCharge).setScale(2, RoundingMode.HALF_UP);
    }
}
