CREATE TABLE parcel_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    parcel_id UUID NOT NULL REFERENCES parcels (id),
    actor_username VARCHAR(32) NOT NULL REFERENCES posttrack_account (username),
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    CHECK (
        (from_status IS NULL AND to_status = 'REGISTERED') OR
        (from_status IS NOT NULL AND from_status IN (
            'REGISTERED', 'AT_WAREHOUSE', 'IN_TRANSIT', 'CUSTOMS', 'AT_DESTINATION',
            'READY_FOR_PICKUP', 'DELIVERED', 'CANCELLED'
        ) AND from_status <> to_status AND to_status IN (
            'AT_WAREHOUSE', 'IN_TRANSIT', 'CUSTOMS', 'AT_DESTINATION',
            'READY_FOR_PICKUP', 'DELIVERED', 'CANCELLED'
        ))
    )
);

CREATE UNIQUE INDEX parcel_events_initial_idx ON parcel_events (parcel_id) WHERE from_status IS NULL;
CREATE INDEX parcel_events_history_idx ON parcel_events (parcel_id, occurred_at, id);
