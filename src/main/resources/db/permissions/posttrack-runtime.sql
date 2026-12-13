GRANT SELECT, INSERT ON posttrack_account TO posttrack_runtime;
GRANT UPDATE (active, token_version) ON posttrack_account TO posttrack_runtime;
GRANT SELECT, INSERT, UPDATE ON facilities, parcels, delivery_tariffs TO posttrack_runtime;
GRANT SELECT, INSERT ON parcel_events, notifications TO posttrack_runtime;
GRANT UPDATE (is_read, read_at) ON notifications TO posttrack_runtime;
GRANT USAGE ON SEQUENCE posttrack_customer_code_seq TO posttrack_runtime;
