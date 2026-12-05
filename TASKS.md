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
docker compose --env-file .env.posttrack -f compose.posttrack.yaml up -d --wait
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
