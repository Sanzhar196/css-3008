# Changelog

## PostTrack Phase 12.1 — Unreleased

- Separate PostgreSQL administration, migration and runtime access.
- Document trusted email enrollment for legacy administrative accounts.
- Update Spring Boot and PostgreSQL JDBC, fix the narrow mobile header, and
  authorize Actuator info for ADMIN.

## PostTrack Phase 12 — Unreleased

- Client notification bell, unread count, parcel links and a paginated inbox.
- Atomic notifications for parcel events and charge finalization, with owner-scoped read operations.

## PostTrack Phase 11 — Unreleased

- Protected QR and Code 128 PNGs, exact tracking lookup, and branded print labels.
- Operator camera scanning with USB and manual entry fallback.

## PostTrack Phase 10 — Unreleased

- Client delivery estimates and ADMIN tariff management for KZT routes.
- Decimal pricing with minimum charges and immutable finalized snapshots on parcels.

## PostTrack Phase 9 — Unreleased

- Immutable CLIENT customer codes assigned in PostgreSQL.
- ADMIN-controlled default Chinese warehouse and a client page with copyable address fields.
- OPERATOR lookup by exact customer code and parcel registration for the selected client.

## PostTrack Phase 8 — Unreleased

- Email sign-in and account registration with names, Kazakhstan phone numbers and server-assigned roles.
- Strong password and confirmation rules, a live checklist, and configurable failed-login throttling.
- V7 preserves existing account identifiers, roles, hashes and parcel ownership. Existing accounts can be enrolled with a trusted email.

## PostTrack MVP 1.0 — Release candidate

- Kazakh client, operator and administrator dashboards with PostgreSQL-backed accounts and JWT access controls.
- Parcel registration, owner-scoped search and tracking, operational status changes, and warehouse and pickup point management.
- Atomic parcel status and tracking events, idempotent updates, and correlation IDs on API responses.
- PostTrack Docker Compose stack with Java 21, non-root execution, and a persistent PostgreSQL 16 database.
- GitHub Actions verification with isolated PostgreSQL and job-specific test credentials.
- Retired the Purchase Requests API and budget integration while preserving Flyway history and the original data.

## Rating 2

- REST: create and read purchase requests with 201, 400, 404, and 409 responses
- Security: JWT login, CLERK and MANAGER roles, 401 and 403 responses
- Config: dev and prod profiles, health and info
- Integration: required budget check before DRAFT → APPROVED, timeout with the row unchanged, correlation ID and failure logging
- Delivery: multi-stage Dockerfile, GitHub Actions verify, local container health 200
- Frozen: bug fixes only until the defense
