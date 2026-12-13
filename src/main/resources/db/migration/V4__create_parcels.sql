CREATE TABLE parcels (
    id UUID PRIMARY KEY,
    tracking_number VARCHAR(35) NOT NULL UNIQUE,
    external_tracking_number VARCHAR(64) NOT NULL,
    marketplace VARCHAR(64) NOT NULL,
    client_username VARCHAR(32) NOT NULL REFERENCES posttrack_account (username),
    product_name VARCHAR(200),
    weight_kg NUMERIC(10, 3) CHECK (weight_kg > 0),
    origin VARCHAR(120),
    destination VARCHAR(120),
    current_facility_id UUID REFERENCES facilities (id),
    destination_pickup_point_id UUID REFERENCES facilities (id),
    status VARCHAR(24) NOT NULL CHECK (status IN (
        'REGISTERED', 'AT_WAREHOUSE', 'IN_TRANSIT', 'CUSTOMS', 'AT_DESTINATION',
        'READY_FOR_PICKUP', 'DELIVERED', 'CANCELLED'
    )),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL CHECK (updated_at >= created_at),
    CONSTRAINT parcels_marketplace_external_key UNIQUE (marketplace, external_tracking_number)
);

CREATE INDEX parcels_client_created_idx ON parcels (client_username, created_at DESC);
CREATE INDEX parcels_external_tracking_idx ON parcels (external_tracking_number);
