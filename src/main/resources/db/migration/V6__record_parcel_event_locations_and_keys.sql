ALTER TABLE parcel_events
    ADD COLUMN facility_id UUID REFERENCES facilities (id),
    ADD COLUMN facility_location TEXT,
    ADD COLUMN transition_key UUID,
    ADD COLUMN requested_facility_id UUID REFERENCES facilities (id);

CREATE UNIQUE INDEX parcel_events_transition_key_idx
    ON parcel_events (parcel_id, transition_key) WHERE transition_key IS NOT NULL;
