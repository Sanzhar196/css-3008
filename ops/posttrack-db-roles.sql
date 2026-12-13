\set ON_ERROR_STOP on
\getenv runtime_password POSTTRACK_RUNTIME_DB_PASSWORD
\getenv migration_password POSTTRACK_MIGRATION_DB_PASSWORD

BEGIN;
DO $$
BEGIN
    IF current_database() <> 'posttrack' OR session_user <> 'posttrack_app' THEN
        RAISE EXCEPTION 'Run this script as the PostTrack database administrator in posttrack';
    END IF;
END $$;
SELECT pg_advisory_xact_lock(18374564);
SELECT format('CREATE ROLE %I', name)
FROM (VALUES ('posttrack_runtime'), ('posttrack_migrator')) AS roles(name)
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec

ALTER ROLE posttrack_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD :'runtime_password';
ALTER ROLE posttrack_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD :'migration_password';
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE TEMPORARY ON DATABASE posttrack FROM PUBLIC;
GRANT CONNECT ON DATABASE posttrack TO posttrack_runtime, posttrack_migrator;
GRANT USAGE ON SCHEMA public TO posttrack_runtime;
GRANT USAGE, CREATE ON SCHEMA public TO posttrack_migrator;
REVOKE CREATE ON SCHEMA public FROM posttrack_runtime;

-- Adopt only the existing PostTrack objects that Flyway or later migrations may change.
ALTER TABLE IF EXISTS public.flyway_schema_history OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.posttrack_account OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.facilities OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.parcels OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.parcel_events OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.delivery_tariffs OWNER TO posttrack_migrator;
ALTER TABLE IF EXISTS public.notifications OWNER TO posttrack_migrator;
ALTER SEQUENCE IF EXISTS public.posttrack_customer_code_seq OWNER TO posttrack_migrator;
DO $$
BEGIN
    IF to_regprocedure('public.assign_posttrack_customer_code()') IS NOT NULL THEN
        ALTER FUNCTION public.assign_posttrack_customer_code() OWNER TO posttrack_migrator;
    END IF;
END $$;
COMMIT;
