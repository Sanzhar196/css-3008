package org.narxoz.tariff;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TariffInput(@NotBlank @Size(max = 120) String name,
                          @NotNull @Valid DeliveryRoute route,
                          @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal pricePerKg,
                          @NotNull @Pattern(regexp = "KZT") String currency,
                          @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal minimumCharge,
                          @NotNull Boolean active) {
    public TariffInput {
        name = name == null ? null : name.strip();
    }
}
