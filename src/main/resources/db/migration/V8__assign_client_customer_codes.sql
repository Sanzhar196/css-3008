CREATE SEQUENCE posttrack_customer_code_seq MAXVALUE 9999999999;

ALTER TABLE posttrack_account ADD COLUMN customer_code VARCHAR(13);

UPDATE posttrack_account
SET customer_code = 'PT-' || lpad(nextval('posttrack_customer_code_seq')::text, 10, '0')
WHERE role = 'CLIENT';

ALTER TABLE posttrack_account
    ADD CONSTRAINT posttrack_customer_code_unique UNIQUE (customer_code),
    ADD CONSTRAINT posttrack_customer_code_client_only CHECK (
        (role = 'CLIENT' AND customer_code IS NOT NULL AND customer_code ~ '^PT-[0-9]{10}$')
        OR (role <> 'CLIENT' AND customer_code IS NULL)
    );

CREATE FUNCTION assign_posttrack_customer_code() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.role = 'CLIENT' THEN
            NEW.customer_code := 'PT-' || lpad(nextval('posttrack_customer_code_seq')::text, 10, '0');
        END IF;
    ELSIF NEW.customer_code IS DISTINCT FROM OLD.customer_code THEN
        RAISE EXCEPTION 'customer code is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER posttrack_customer_code_write
    BEFORE INSERT OR UPDATE OF customer_code ON posttrack_account
    FOR EACH ROW EXECUTE FUNCTION assign_posttrack_customer_code();
