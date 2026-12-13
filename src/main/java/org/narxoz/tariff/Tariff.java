package org.narxoz.tariff;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "delivery_tariffs")
public class Tariff {
    @Id
    private UUID id;
    private String name;
    @Embedded
    private DeliveryRoute route;
    @Column(precision = 12, scale = 2)
    private BigDecimal pricePerKg;
    private String currency;
    @Column(precision = 12, scale = 2)
    private BigDecimal minimumCharge;
    private boolean active;
    private Instant createdAt;
    private Instant updatedAt;

    protected Tariff() {}

    Tariff(TariffInput input) {
        id = UUID.randomUUID();
        createdAt = Instant.now();
        update(input);
    }

    void update(TariffInput input) {
        name = input.name();
        route = input.route();
        pricePerKg = input.pricePerKg();
        currency = input.currency();
        minimumCharge = input.minimumCharge();
        active = input.active();
        updatedAt = Instant.now();
    }

    TariffView view() {
        return new TariffView(id, name, route, pricePerKg, currency, minimumCharge, active, createdAt, updatedAt);
    }

    public record TariffView(UUID id, String name, DeliveryRoute route, BigDecimal pricePerKg,
                             String currency, BigDecimal minimumCharge, boolean active,
                             Instant createdAt, Instant updatedAt) {}
}
