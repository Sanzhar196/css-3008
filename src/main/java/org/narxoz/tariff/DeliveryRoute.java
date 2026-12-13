package org.narxoz.tariff;

import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.Locale;

@Embeddable
public record DeliveryRoute(
        @NotNull @Pattern(regexp = "[A-Z]{2}") String originCountry,
        @NotNull @Pattern(regexp = "[A-Z]{2}") String destinationCountry) {

    public DeliveryRoute {
        originCountry = normalize(originCountry);
        destinationCountry = normalize(destinationCountry);
    }

    private static String normalize(String code) {
        return code == null ? null : code.strip().toUpperCase(Locale.ROOT);
    }
}
