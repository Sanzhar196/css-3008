CREATE TABLE posttrack_account (
    username VARCHAR(32) PRIMARY KEY CHECK (username ~ '^[a-z0-9][a-z0-9_.-]{2,31}$'),
    password_hash VARCHAR(68) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('CLIENT', 'OPERATOR', 'ADMIN')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    token_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

DO $$
BEGIN
    IF to_regclass('registration.account') IS NOT NULL THEN
        INSERT INTO posttrack_account (username, password_hash, role, created_at)
        SELECT username, password_hash, 'CLIENT', created_at
        FROM registration.account;
    END IF;
END $$;
