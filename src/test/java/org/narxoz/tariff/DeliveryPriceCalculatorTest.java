package org.narxoz.tariff;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeliveryPriceCalculatorTest {
    @Test
    void appliesMinimumBeforeRounding() {
        assertEquals(new BigDecimal("5.00"),
                DeliveryPriceCalculator.calculate(new BigDecimal("0.125"), new BigDecimal("10.00"),
                        new BigDecimal("5.00")));
    }

    @Test
    void roundsTheFinalKztAmountHalfUpToTwoDecimalPlaces() {
        assertEquals(new BigDecimal("1.01"),
                DeliveryPriceCalculator.calculate(new BigDecimal("1.005"), BigDecimal.ONE, BigDecimal.ZERO));
        assertEquals(new BigDecimal("1.00"),
                DeliveryPriceCalculator.calculate(new BigDecimal("1.004"), BigDecimal.ONE, BigDecimal.ZERO));
    }

    @Test
    void rejectsInvalidPricingInputs() {
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryPriceCalculator.calculate(BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryPriceCalculator.calculate(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryPriceCalculator.calculate(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE.negate()));
    }
}
