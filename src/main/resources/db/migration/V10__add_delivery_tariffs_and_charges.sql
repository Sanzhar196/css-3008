CREATE TABLE delivery_tariffs (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL CHECK (btrim(name) <> ''),
    origin_country VARCHAR(2) NOT NULL CHECK (origin_country ~ '^[A-Z]{2}$'),
    destination_country VARCHAR(2) NOT NULL CHECK (destination_country ~ '^[A-Z]{2}$'),
    price_per_kg NUMERIC(12, 2) NOT NULL CHECK (price_per_kg > 0),
    currency VARCHAR(3) NOT NULL CHECK (currency = 'KZT'),
    minimum_charge NUMERIC(12, 2) NOT NULL CHECK (minimum_charge >= 0),
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL CHECK (updated_at >= created_at)
);

CREATE UNIQUE INDEX delivery_tariffs_active_route_idx
    ON delivery_tariffs (origin_country, destination_country) WHERE active;

ALTER TABLE parcels
    ADD COLUMN charge_tariff_id UUID REFERENCES delivery_tariffs (id),
    ADD COLUMN charge_tariff_name VARCHAR(120),
    ADD COLUMN charge_origin_country VARCHAR(2),
    ADD COLUMN charge_destination_country VARCHAR(2),
    ADD COLUMN charge_price_per_kg NUMERIC(12, 2),
    ADD COLUMN charge_minimum NUMERIC(12, 2),
    ADD COLUMN charge_weight_kg NUMERIC(10, 3),
    ADD COLUMN charge_currency VARCHAR(3),
    ADD COLUMN charge_amount NUMERIC(20, 2),
    ADD COLUMN charge_finalized_at TIMESTAMPTZ,
    ADD CONSTRAINT parcels_charge_complete CHECK (
        num_nonnulls(charge_tariff_id, charge_tariff_name, charge_origin_country, charge_destination_country,
                     charge_price_per_kg, charge_minimum, charge_weight_kg, charge_currency, charge_amount,
                     charge_finalized_at) = 0
        OR (
            num_nonnulls(charge_tariff_id, charge_tariff_name, charge_origin_country, charge_destination_country,
                         charge_price_per_kg, charge_minimum, charge_weight_kg, charge_currency, charge_amount,
                         charge_finalized_at) = 10
            AND charge_currency = 'KZT' AND charge_weight_kg > 0 AND charge_price_per_kg > 0 AND charge_minimum >= 0
            AND charge_amount = round(greatest(charge_price_per_kg * charge_weight_kg, charge_minimum), 2)
        )
    );
