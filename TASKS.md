# PostTrack development roadmap

## Phase 1 — Branch and isolated development environment

- Start from `5b9f001` on `feature/posttrack`.
- Use PostgreSQL 16 on `5434` for development and `5435` for Maven tests. The existing Spring Boot UI runs on `8082`.
- Verify Flyway and the actual database identities, Maven tests, and Actuator health.

### Local commands

Copy `.env.posttrack.example` to `.env.posttrack` on first setup. Fill the
database passwords and generate different signing keys for
`POSTTRACK_JWT_SECRET` and `POSTTRACK_TEST_JWT_SECRET` with
`openssl rand -hex 32`. Keep the file private.

```sh
cd /Users/sanzar/Downloads/Lab1
docker compose --env-file .env.posttrack -f compose.posttrack.yaml build app
docker compose --env-file .env.posttrack -f compose.posttrack.yaml up -d --wait db test-db
docker compose --env-file .env.posttrack -f compose.posttrack.yaml --profile app run --rm migrate
set -a
. ./.env.posttrack
set +a
mvn -q verify
mvn spring-boot:run
```

Open [PostTrack](http://localhost:8082/) and check
[Actuator health](http://localhost:8082/actuator/health). Client registration
is available in the default profile. Surefire uses `posttrack_test` regardless
of the Spring profiles chosen by the tests.

## Phase 2 — Registration and access rules

PostgreSQL accounts support CLIENT, OPERATOR and ADMIN. Public registration
creates CLIENT accounts. An ADMIN can create and enable or disable OPERATOR
accounts from the existing frontend. See README.md for initial ADMIN bootstrap
and the role permissions for PostTrack.

## Phase 3 — Parcels and tracking history

Facilities, parcels and initial tracking events use migrations V3–V5.
The client dashboard loads owner-scoped parcels and tracking results. Operators
can register parcels and assign details. Admins can read parcels and manage
facilities.

## Phase 4 — Operational status and tracking timeline

Operators change statuses according to the transition policy. PostgreSQL
serializes updates per parcel and persists status and history together.
Clients read only their own timeline. Admins and operators can read all parcel
histories. The existing dashboard displays progress, event dates and locations.

## Phase 5 — Frontend redesign

The existing HTML, CSS and JavaScript provide Kazakh login and registration,
and responsive CLIENT, OPERATOR and ADMIN dashboards. Search, status filters,
statistics and tracking history use existing API data.

## Phase 6 — Retire Purchase Requests

Remove the Purchase Requests API and frontend, the budget check and legacy-only
tests. Keep shared API and security coverage on active PostTrack endpoints.
Keep Flyway history and all database records. Swagger documents the active
PostTrack API and its Bearer authentication scheme.

## Phase 7 — Docker, CI and MVP release candidate

- Build `posttrack:local` and run the Compose `app` service on localhost:8082.
  Use the existing PostTrack database volume and Docker DNS name `db`.
- Verify health, account roles, parcel tracking, persistence after restart,
  restricted Actuator routes and non-root execution.
- Verify against an isolated PostgreSQL 16 database with Java 21 in CI.
- Prepare the changelog and release notes. Publishing requires approval and
  a successful GitHub Actions run for the release commit.

## Phase 8 — Email authentication and registration

- Validate and normalize contact details in public registration; assign CLIENT server-side.
- Enforce password strength and BCrypt's UTF-8 byte limit. Authenticate with email
  and limit repeated failed logins by source.
- Keep JWT subjects and parcel ownership tied to immutable account IDs.
- Apply V7 and enroll verified emails on existing accounts through trusted
  PostTrack database administration. See the migration procedure in README.
- Verify account roles and token invalidation, mobile forms, Maven and Compose.

## Phase 9 — Customer codes and personal warehouse address

- Backfill immutable CLIENT codes with V8 and extend warehouse records with V9.
- Verify the unavailable state and the client copy controls. Use synthetic data
  only in isolated verification. Populate the working warehouse from verified details.
- Verify access by role, operator code lookup and parcel ownership, Maven and Compose.

## Phase 10 — Delivery prices and tariffs

- Administer active and inactive tariffs per route in KZT.
- Quote from an active tariff and entered weight in the client dashboard.
- Finalize a weighed parcel's charge with a persistent tariff snapshot.
- Verify rounding, minimums, authorization, missing tariffs and snapshot
  stability after tariff edits. Use synthetic tariff values in tests only.

## Phase 11 — QR codes, barcodes and scanning

- Generate owner-scoped QR and Code 128 labels from internal tracking numbers.
- Provide exact lookup, camera scanning on supported browsers, USB/manual entry,
  and staff print/download controls.
- Verify both decoded payloads, authorization and the read-only scan flow.
- Run Maven verify and Node scanner tests. Verify camera and print availability
  separately from simulated browser APIs.

## Phase 12 — Notification Center

- Persist parcel and charge notifications with Flyway V11.
- Show owner-scoped in-app notifications with Kazakh messages and read controls.
- Verify transactional rollback, idempotency, ownership and read state in Maven.
- Verify serial polling and logout in Node and check the UI in Docker and a browser.

## Phase 12.1 — Audit fixes and stabilization

- Recover the existing ADMIN through trusted email enrollment.
- Run Flyway and the application under separate PostgreSQL roles.
- Update Spring Boot within major version 3 and patch PostgreSQL JDBC.
- Correct the mobile header layout and restrict Actuator info to ADMIN.
