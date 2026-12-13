# PostTrack

PostTrack is a Kazakh-language logistics workspace for account registration,
parcel registration, owner-scoped tracking, and warehouse and pickup point management.

## Architecture and persistence

- `handler` and `config` provide authentication, registration, JWT roles, API errors,
  and correlation IDs.
- `parcel` owns parcel registration, status transitions, filtering and tracking
  history. PostgreSQL holds a row lock for status changes and saves the parcel
  and its event in one transaction.
- `facility` manages warehouses and pickup points, including active-state checks.
- The server hosts the HTML, CSS and JavaScript. The frontend calls the PostTrack API.

PostgreSQL schema changes use Flyway. Hibernate validates mapped tables.
Phase 6 retired the Purchase Requests API, UI and budget check. The original
`purchase_request` table, its records and all existing migration files are retained
for compatibility with existing databases. Development and tests use isolated
PostTrack databases. The university branch and database remain frozen.

## Run and test

For a first setup, copy `.env.posttrack.example` to `.env.posttrack`, keep
the file private (`chmod 600 .env.posttrack`), and fill in separate database
passwords and JWT keys. Generate each key independently with `openssl rand -hex 32`.
When reusing a PostgreSQL volume, keep its existing administrator password
(`POSTTRACK_DB_PASSWORD`) and add independent values for
`POSTTRACK_MIGRATION_DB_PASSWORD` and `POSTTRACK_RUNTIME_DB_PASSWORD`.

### Run with Docker Compose

```sh
docker compose --env-file .env.posttrack -f compose.posttrack.yaml build app
docker compose --env-file .env.posttrack -f compose.posttrack.yaml up -d --wait app
curl -fsS http://localhost:8082/actuator/health
```

The `app` service uses the `prod` profile and connects to
`jdbc:postgresql://db:5432/posttrack` on the Compose network. It uses
`posttrack:local`, a Java 21 JRE image running as UID and GID 10001.
The database uses the existing `posttrack-lab1_dev_data` volume. Compose binds
the UI and API to `127.0.0.1:8082`. Stop a native Spring Boot process listening
on the same port before starting the app container.

The one-shot `db-roles` service uses the cluster administrator `posttrack_app`
to provision `posttrack_migrator` and `posttrack_runtime`. It transfers only
PostTrack objects that Flyway needs to manage. The `migrate` service applies
Flyway and grants the explicit runtime allowlist in
`src/main/resources/db/permissions/posttrack-runtime.sql`. The application
receives only the runtime database password. The runtime role cannot create
schema objects, delete rows, change account roles or modify migration history.
Keep the database administrator and migration credentials outside the app service.
For PostgreSQL outside Compose, provision equivalent database roles and run the
migration entry point with the migration credential before starting the app.

The JWT key and optional initial ADMIN credentials enter the app at runtime. Once the initial ADMIN can sign in, omit the bootstrap credentials
and run `up -d --wait app` again to apply the environment change.
To stop only the app, use `docker compose --env-file .env.posttrack -f compose.posttrack.yaml stop app`.

### Run with Maven

```sh
docker compose --env-file .env.posttrack -f compose.posttrack.yaml build app
docker compose --env-file .env.posttrack -f compose.posttrack.yaml up -d --wait db test-db
docker compose --env-file .env.posttrack -f compose.posttrack.yaml --profile app run --rm migrate
set -a
. ./.env.posttrack
set +a
mvn -q verify
mvn spring-boot:run
```

Maven development uses the `dev` profile and PostgreSQL on port `5434` as
`posttrack_runtime`. Run the migration step again after adding migrations.
Surefire uses `posttrack_test` on port `5435` and its own signing key.
GitHub Actions provisions PostgreSQL 16 on that same test port, generates
job-specific test credentials and runs `mvn -B -ntp verify` with Java 21.

Open [sign-in](http://localhost:8082/) or [client registration](http://localhost:8082/register.html).
The token issuer is `posttrack`. The browser keeps access tokens in memory.

## Accounts and access

| Route | Permission |
| --- | --- |
| `POST /api/v1/auth/register` | Public. Creates a CLIENT regardless of any role sent in the JSON. |
| `POST /api/v1/auth/login` | Public. Takes email and password. Returns a 15-minute HS256 bearer token for an active account. |
| `GET /api/me` | CLIENT, OPERATOR or ADMIN |
| `GET /api/v1/admin/operators` | ADMIN lists operator accounts. |
| `POST /api/v1/admin/operators` | ADMIN creates an OPERATOR using the same fields as client registration. |
| `PATCH /api/v1/admin/operators/{username}` | ADMIN enables or disables an OPERATOR using `{"active": false}` or `{"active": true}`. |
| Health, sign-in, registration and springdoc | Public |

Registration requires `firstName`, `lastName`, `email`, `phone`, `password`
and `confirmPassword`. Email is trimmed and stored in lowercase. PostgreSQL
enforces case-insensitive uniqueness. The app stores Kazakhstan contact
numbers in `+76…` or `+77…` format and accepts standard domestic or formatted entry.
Password creation requires at least 12 Unicode characters, including uppercase,
lowercase, a digit and a punctuation or symbol character. The confirmation must
match. BCrypt receives at most 72 UTF-8 bytes. Existing passwords keep working
after email enrollment if they fit BCrypt's input limit.

Login returns the same `401` response for unknown emails, wrong passwords and
disabled accounts. Each instance limits failed login attempts by source IP.
Configure `POSTTRACK_LOGIN_MAX_FAILURES` (default `10`) and
`POSTTRACK_LOGIN_WINDOW` (default `PT5M`). The limit returns `429` with
`Retry-After`. Successful logins do not consume the failure allowance.
The limiter uses the connection's source address and state resets on app restart.
Deployments with a reverse proxy should account for shared source addresses.

### Existing accounts and initial ADMIN

V7 adds nullable contact fields to existing rows. The `username` column remains
the stable account ID used in JWT subjects, parcel ownership and event history.
The migration leaves existing IDs, roles, hashes, account status and ownership
intact. Accounts without email remain in the database and cannot sign in until
an authorized database operator links an address verified through a trusted
channel. Complete privileged enrollments before opening registration to others.
A registration claiming an address never grants staff privileges. There is no
automatic verification or password reset.

For an existing ADMIN or OPERATOR, first confirm control of the email address
with the account holder through a trusted channel. Connect to the main PostTrack
database using `docker compose --env-file .env.posttrack -f compose.posttrack.yaml exec db psql -X -U posttrack_app -d posttrack`.
Confirm `SELECT current_database();` returns `posttrack`, then bind the address to the original account ID. Confirm the role and
identity before running the update. An occupied address fails the unique
constraint and requires separate identity review. Keep passwords and hashes
out of the enrollment process.

```sql
BEGIN;
\prompt 'Existing account ID: ' account_id
\prompt 'Expected existing role: ' account_role
\prompt 'Verified email address: ' account_email
UPDATE posttrack_account
SET email = lower(btrim(:'account_email') COLLATE "C")
WHERE username = :'account_id' AND role = :'account_role' AND active AND email IS NULL
RETURNING username, role;
```

Run `COMMIT;` after checking that the expected single row was returned.
Use `ROLLBACK;` if the result differs or a constraint fails. After commit, ask the
account holder to sign in with the enrolled email and the existing password.
Verify the ADMIN role in the profile. No password or hash is part of enrollment.

On a database without an ADMIN, set `POSTTRACK_ADMIN_EMAIL` and
`POSTTRACK_ADMIN_PASSWORD` before startup. The password uses the same
strength requirements. Bootstrap creates one ADMIN and leaves existing accounts
in place. Once login is confirmed, remove the bootstrap variables from runtime
configuration. Disabling an operator invalidates outstanding tokens.
Re-enabling the operator requires signing in again.

Transition note for clients imported from the original registration schema:
V2 retained their BCrypt hashes and assigned CLIENT. V7 preserves those rows
and they follow the same trusted enrollment process.

## Parcel Management

| Method and route | Access | Purpose |
| --- | --- | --- |
| `POST /api/v1/parcels` | CLIENT | Submit `marketplace` and `externalTrackingNumber` for the signed-in account. |
| `POST /api/v1/parcels/on-behalf` | OPERATOR | Register for an active client using `clientCode`, `clientEmail` or `clientUsername`, plus `marketplace` and `externalTrackingNumber`. Supply exactly one client identifier. |
| `GET /api/v1/parcels` | CLIENT, OPERATOR, ADMIN | List a page of parcels, newest first. Optional `trackingNumber` and `status` are combined. Clients see only their own rows. |
| `GET /api/v1/parcels/summary` | CLIENT, OPERATOR, ADMIN | Count visible parcels as `total`, `active`, and `delivered`, across all pages and filters. |
| `GET /api/v1/parcels/{id}` | CLIENT, OPERATOR, ADMIN | Read parcel details. A parcel outside a client's scope returns 404. |
| `GET /api/v1/parcels/{id}/history` | CLIENT, OPERATOR, ADMIN | Read tracking events from oldest to newest. Clients can read only their own parcel history and see no actor usernames. |
| `GET /api/v1/parcels/{id}/transitions` | OPERATOR | Read the next statuses allowed by the current parcel status. Facility requirements still apply. |
| `PUT /api/v1/parcels/{id}/status` | OPERATOR | Set `status` and optionally `facilityId`. An optional UUID `Idempotency-Key` allows a retry even after the parcel advances. |
| `PUT /api/v1/parcels/{id}/details` | OPERATOR | Replace product, weight in kg, cities or locations, current facility and destination pickup point. Use null for an unassigned value. |
| `GET /api/v1/facilities` | OPERATOR, ADMIN | List facilities. Operators see active facilities; admins also see inactive ones. |
| `POST /api/v1/facilities` | ADMIN | Create a warehouse or pickup point. |
| `PUT /api/v1/facilities/{id}` | ADMIN | Update the name, city, address or active state. Code and type remain fixed. |

Registration starts at `REGISTERED` with a server-generated PostTrack number.
Marketplace and external number form a case-insensitive unique pair across
accounts. A duplicate returns `409 DUPLICATE`. The parcel and its initial event
commit in the same transaction. Weight can be absent until measured. Assignments
require active facilities, and the destination facility must be a pickup point.

The list returns a JSON array with zero-based `page` (default 0) and
`size` from 1 to 100 (default 20). The `X-Has-Next-Page` response header indicates
whether more parcels match. `trackingNumber` matches the internal or marketplace
number, and `status` takes a parcel status such as `REGISTERED`.
Summary counters use the same role and ownership scope. Active excludes
delivered and cancelled parcels.

The dashboards derive counts and details from the PostTrack API. Operators
register on behalf of clients, assign details and update status. Admins can read
all parcels and manage facilities and operators.

Use `/#/parcels/{uuid}` to link to a parcel from the list, notifications or scanner.
The sign-in page preserves this link on a fresh load so the card opens after
login. The API still checks each recipient's access to the parcel. Browser Back
returns to the previous section or list without resetting its active filters.

### Status transition policy

| From | Allowed next status |
| --- | --- |
| REGISTERED | AT_WAREHOUSE, CANCELLED |
| AT_WAREHOUSE | IN_TRANSIT, CANCELLED |
| IN_TRANSIT | CUSTOMS, AT_DESTINATION |
| CUSTOMS | IN_TRANSIT, AT_DESTINATION |
| AT_DESTINATION | READY_FOR_PICKUP |
| READY_FOR_PICKUP | DELIVERED |
| DELIVERED, CANCELLED | Terminal |

For `AT_WAREHOUSE`, select an active warehouse or reuse the current active warehouse.
For `AT_DESTINATION`, select an active arrival facility. If it is a pickup point,
it must match the parcel's assigned destination pickup point. `READY_FOR_PICKUP`
uses the assigned active pickup point. `DELIVERED` requires the parcel to already
be at that point. Transit, customs and cancellation retain the last facility.

PostgreSQL locks the parcel row while the status and tracking event are saved in
one transaction. A request that repeats the current status and facility adds
zero events. Retrying a successful change with the same UUID key and payload
returns the latest parcel state and adds zero events. An invalid transition or
key reuse with a different payload returns `409 INVALID_TRANSITION`. Invalid
facility selections return `400 VALIDATION`. Errors include a correlation ID.

The timeline records the authenticated actor, a server timestamp and the
facility address at the time of the event. Earlier events with no recorded
facility display no location. The dashboard uses the API for current status,
delivery progress and chronological history.

## Personal warehouse address

V8 assigns an immutable `PT-` customer code with ten digits to each CLIENT,
including accounts created before this feature. The code is unique in PostgreSQL
and identifies a client for parcel registration. Authentication and ownership
still use the original account ID.

| Method and route | Access | Purpose |
| --- | --- | --- |
| `GET /api/v1/me/warehouse-address` | CLIENT | Read the signed-in client's code and published warehouse address. When no address is published, `address` is null. |
| `GET /api/v1/clients/by-code/{code}` | OPERATOR | Look up an active client by exact code and view their name and code. |

V9 extends existing facility records. In the ADMIN dashboard, open
**Қоймалар мен алу пункттері** and create or edit a warehouse using the actual
recipient, international contact phone, and postal address supplied by the
warehouse. Use country code `CN`, enter the province, city, street address
and six-digit postal code, and select **Қытайдағы әдепкі қойма**. Saving another
default replaces the previous selection. An inactive warehouse is unpublished.
The facility API accepts these settings in the optional `warehouseAddress`
object. No warehouse address is seeded by the migration.

Clients can open **Қытайдағы мекенжайым**, copy individual fields or the full
address, and keep the code attached to the recipient's name on the marketplace
order. Operators search by code before registering a parcel on the client's behalf.

## Delivery pricing

V10 adds delivery tariffs and a charge snapshot on parcels. Existing parcels
start with an unset delivery charge. ADMIN can create, edit and deactivate
tariffs on **Жеткізу тарифтері**. One active tariff is allowed per ordered
country pair. Inactive tariffs stay available for administration. The migration
contains no commercial prices.

| Method and route | Access | Purpose |
| --- | --- | --- |
| `GET /api/v1/delivery-tariffs` | ADMIN | List active and inactive tariffs. |
| `POST /api/v1/delivery-tariffs` | ADMIN | Create a tariff using a name, `route`, `pricePerKg`, `minimumCharge`, `currency` and `active`. |
| `PUT /api/v1/delivery-tariffs/{id}` | ADMIN | Edit a tariff or deactivate it. |
| `POST /api/v1/delivery-tariffs/quote` | CLIENT, OPERATOR, ADMIN | Estimate `{route, weightKg}` using the active tariff. A missing tariff returns 404. |
| `PUT /api/v1/parcels/{id}/delivery-price` | OPERATOR, ADMIN | Finalize the charge using a route and the parcel's saved measured weight. |

A route contains two-letter `originCountry` and `destinationCountry` codes.
The only supported currency is KZT. The rate must be positive and the minimum
charge non-negative. Rates and minimums allow two decimal places, and weight
allows three. The price is `max(weightKg × pricePerKg, minimumCharge)`, rounded
once to two decimal places using `HALF_UP`. API amounts serialize as decimal
strings to preserve monetary precision.

The client calculator is an estimate. Finalization requires measured weight
and a parcel that has not been cancelled. The parcel and the selected tariff
are locked while the amount, tariff ID and name, route, currency, rate, minimum,
billed weight and timestamp are saved. Repeating finalization with the same
route returns the saved snapshot. A different route returns a conflict. Later
tariff or measured weight changes do not recalculate finalized charges.

## Parcel codes and scanning

PostTrack generates QR and Code 128 PNGs on demand with ZXing. The payload is
the internal `PT-…` tracking number. Images have no public links, are not stored,
and are served with `Cache-Control: no-store`.

| Method and route | Access | Purpose |
| --- | --- | --- |
| `GET /api/v1/parcels/lookup?trackingNumber=…` | CLIENT, OPERATOR, ADMIN | Read the exact internal tracking number. An unknown number or parcel outside client ownership returns 404. |
| `GET /api/v1/parcels/{id}/label/qr` | CLIENT, OPERATOR, ADMIN | Download the QR code as PNG. |
| `GET /api/v1/parcels/{id}/label/barcode` | CLIENT, OPERATOR, ADMIN | Download the Code 128 barcode as PNG. |

A client can copy the tracking number and download both codes from their parcel
details. An operator or admin can download a combined PostTrack PNG label or
open the browser's print dialog from that same view. Print layout shows only
the label with both codes and the visible tracking number.

Operators use **Жөнелтілімді сканерлеу** to read a code with a camera, USB
keyboard-wedge scanner, or manual input. For USB, focus the
tracking field and use the scanner's Enter suffix or submit the form. Camera
mode needs a secure context and native BarcodeDetector support for QR or Code
128. If unavailable or denied, the input and Find button remain usable.
Successful camera reads stop capture. The result opens the existing parcel
view, where permitted status changes remain explicit operator actions.

Run the browser logic tests with `node --test src/test/js/*.test.mjs` on Node 24.
The Maven suite decodes both PNG formats and checks parcel ownership and roles.

## Notification Center

The CLIENT dashboard shows an unread count, recent notifications and a
paginated inbox. Opening a parcel link loads its details. The inbox supports
marking one notification or all notifications as read. Refresh runs roughly
every 30 seconds after the previous request completes and stops on logout.

| Method and route | Purpose |
| --- | --- |
| `GET /api/v1/notifications?page=0&size=20` | Newest-first page with `items`, `page`, `size` and `hasNext`. |
| `GET /api/v1/notifications/unread-count` | Returns `unreadCount` for the signed-in account. |
| `PATCH /api/v1/notifications/{id}/read` | Mark an owned notification as read. Returns 204, or 404 for an unknown ID or another account's notification. |
| `PATCH /api/v1/notifications/read-all` | Mark the current account's unread notifications as read. Returns 204. |

Notifications start with new parcel operations after Flyway V11. PostgreSQL
stores registration, status, pickup, delivery, cancellation and finalized
charge notices in the same transaction as the business operation. A unique
reference associates each notice with its parcel event or finalized charge.
Messages use a localization key and structured parameters. The dashboard
renders them in Kazakh.

## OpenAPI and diagnostics

Open [Swagger UI](http://localhost:8082/swagger-ui.html) or
[`/v3/api-docs`](http://localhost:8082/v3/api-docs). The public registration and
login routes issue accounts and tokens. Use the Bearer authorization scheme for
protected endpoints. Role and ownership rules apply to Swagger requests too.

Before Spring Security runs, the correlation filter accepts a valid
`X-Correlation-Id` or generates a UUID. The response header, API error body and
MDC logs share that value. Public health is available at `/actuator/health`.
`GET /actuator/info` requires an ADMIN bearer token. Anonymous requests return
401 and authenticated non-ADMIN requests return 403. Actuator `metrics`,
`env` and `heapdump` are excluded from HTTP exposure and return 404.

## Release

See the [MVP 1.0 release notes](RELEASE_NOTES.md) and [changelog](CHANGELOG.md).

The university snapshot and its CI evidence are preserved at [5b9f001](https://github.com/Sanzhar196/css-3008/commit/5b9f001).
