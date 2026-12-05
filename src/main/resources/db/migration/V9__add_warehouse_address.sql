ALTER TABLE facilities
    ADD COLUMN country_code VARCHAR(2),
    ADD COLUMN province VARCHAR(120),
    ADD COLUMN postal_code VARCHAR(24),
    ADD COLUMN recipient VARCHAR(120),
    ADD COLUMN contact_phone VARCHAR(16),
    ADD COLUMN default_chinese_warehouse BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT facility_warehouse_address_type CHECK (
        type = 'WAREHOUSE' OR num_nonnulls(country_code, province, postal_code, recipient, contact_phone) = 0
    ),
    ADD CONSTRAINT facility_country_code_format CHECK (country_code ~ '^[A-Z]{2}$'),
    ADD CONSTRAINT facility_contact_phone_format CHECK (contact_phone ~ '^[+][1-9][0-9]{6,14}$'),
    ADD CONSTRAINT facility_default_chinese_warehouse_details CHECK (
        NOT default_chinese_warehouse OR (
            type = 'WAREHOUSE' AND active AND country_code IS NOT DISTINCT FROM 'CN'
            AND coalesce(postal_code, '') ~ '^[0-9]{6}$'
            AND coalesce(btrim(province), '') <> ''
            AND coalesce(btrim(recipient), '') <> ''
            AND contact_phone IS NOT NULL
            AND btrim(city) <> '' AND btrim(address) <> ''
        )
    );

CREATE UNIQUE INDEX facility_one_default_chinese_warehouse
    ON facilities (default_chinese_warehouse) WHERE default_chinese_warehouse;
