CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    recipient_account_id VARCHAR(32) NOT NULL REFERENCES posttrack_account (username),
    parcel_id UUID NOT NULL REFERENCES parcels (id),
    type VARCHAR(32) NOT NULL CHECK (type IN (
        'PARCEL_REGISTERED', 'PARCEL_STATUS_CHANGED', 'PARCEL_READY_FOR_PICKUP',
        'PARCEL_DELIVERED', 'PARCEL_CANCELLED', 'DELIVERY_PRICE_FINALIZED'
    )),
    message_key VARCHAR(64) NOT NULL,
    message_params JSONB NOT NULL CHECK (jsonb_typeof(message_params) = 'object'),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    read_at TIMESTAMPTZ,
    event_reference VARCHAR(80) NOT NULL UNIQUE,
    CHECK (is_read = (read_at IS NOT NULL))
);

CREATE INDEX notifications_recipient_created_idx
    ON notifications (recipient_account_id, created_at DESC, id DESC);
CREATE INDEX notifications_recipient_unread_idx
    ON notifications (recipient_account_id) WHERE NOT is_read;
CREATE INDEX notifications_parcel_idx ON notifications (parcel_id);
