package org.narxoz.facility;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record WarehouseAddress(
        @Pattern(regexp = "[A-Z]{2}") String countryCode,
        @Size(max = 120) String province,
        @Size(max = 24) String postalCode,
        @Size(max = 120) String recipient,
        @Pattern(regexp = "[+][1-9][0-9]{6,14}") String contactPhone,
        boolean defaultChineseWarehouse) {

    public WarehouseAddress {
        countryCode = clean(countryCode);
        countryCode = countryCode == null ? null : countryCode.toUpperCase(Locale.ROOT);
        province = clean(province);
        postalCode = clean(postalCode);
        recipient = clean(recipient);
        contactPhone = clean(contactPhone);
    }

    boolean hasDetails() {
        return countryCode != null || province != null || postalCode != null || recipient != null || contactPhone != null;
    }

    private static String clean(String field) {
        return field == null || field.isBlank() ? null : field.strip();
    }
}
