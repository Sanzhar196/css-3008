ALTER TABLE posttrack_account
    ADD COLUMN first_name VARCHAR(80),
    ADD COLUMN last_name VARCHAR(80),
    ADD COLUMN email VARCHAR(254),
    ADD COLUMN phone VARCHAR(12),
    ADD CONSTRAINT posttrack_account_email_format CHECK (
        email IS NULL OR (
            email = lower(email COLLATE "C")
            AND email COLLATE "C" ~ '^[!-~]+$'
            AND email ~ '^[^@[:space:]]+@[^@[:space:]]+$'
        )
    ),
    ADD CONSTRAINT posttrack_account_kz_phone CHECK (phone IS NULL OR phone ~ '^[+]7[67][0-9]{9}$');

CREATE UNIQUE INDEX posttrack_account_email_unique
    ON posttrack_account (lower(email COLLATE "C")) WHERE email IS NOT NULL;
