# PostTrack

PostTrack is a Kazakh-language logistics workspace for account registration,
parcel registration, owner-scoped tracking, and warehouse and pickup point management.

## Architecture and persistence

PostTrack is a modular monolith. One Spring Boot process serves the browser UI
and REST API. PostgreSQL stores the business data.

- `handler` and `config` provide authentication, registration, JWT roles, API errors,
  and correlation IDs.
- `parcel` owns parcel registration, status transitions, filtering and tracking
  history. PostgreSQL holds a row lock while the new status, tracking event
  and notification are saved in one transaction.
- `facility` manages warehouses and pickup points, including active-state checks.
- `tariff` calculates estimates and stores the finalized charge with the tariff
  values used for that parcel.
- `notification` stores parcel and pricing events as notifications, with
  recipient-scoped reads and read-state updates.

The browser uses native HTML, CSS and JavaScript modules. The entry pages
`/` and `/register.html` load public style sheets, scripts and images from
`/assets/` (`src/main/resources/static/assets`). `app.js` initializes the dashboard, `router.js`
resolves role-aware page and parcel links, and `api-session.js` handles Bearer
tokens, correlation IDs and JSON request options. `ui.js` provides shared DOM,
feedback and formatting functions. `parcel-status.js` provides status labels
to the parcel and notification views. `parcels.js` coordinates the parcel
workspace session. `parcel-list.js` handles search, status filters, pagination
and registration. `parcel-detail.js` renders the card and tracking history
and handles operational updates. `facility-management.js` manages warehouse
and pickup-point forms and provides the facility list for parcel controls.
Spring Security and the backend services
enforce the API's role and ownership rules.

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

### Local HTTPS and reverse proxy

To use HTTP and HTTPS together on the existing local PostTrack database, run
the following from the project root. Use a private `.env.posttrack` file with
the database passwords and JWT key. A fresh database also needs the initial
ADMIN email and password. Remove those bootstrap values after the first login.

```sh
posttrack_compose() {
  docker compose --env-file .env.posttrack -f compose.posttrack.yaml \
    -f compose.posttrack.https.yaml -f compose.posttrack.loopback.yaml "$@"
}
posttrack_compose up -d --build --wait proxy

curl --fail http://localhost:8082/actuator/health
ca_file="$(mktemp)"
posttrack_compose cp proxy:/data/caddy/pki/authorities/local/root.crt "$ca_file"
curl --fail --cacert "$ca_file" https://localhost:8443/actuator/health
rm -f "$ca_file"
```

The loopback overlay keeps direct HTTP on `127.0.0.1:8082` and the development
database on `127.0.0.1:5434`. Compose reads all three files from the project.
If you only need access through Caddy, omit the loopback overlay.

Open `https://localhost:8443/`. HTTP on `http://localhost:8083/` redirects to
HTTPS and keeps the path and query. Caddy issues a local certificate. Use the
exported root certificate with clients for this local environment. The app and
database communicate over the Docker network. Tomcat accepts forwarded client
IP, scheme and port only from the proxy's exact address. Caddy sets the forwarded headers
from the connection and removes the incoming `Forwarded` header.

The application returns `Content-Security-Policy-Report-Only`. Check the browser's
developer console for violations. The policy does not block resources and does
not send reports to an external collector. Before a public deployment, use a
real hostname and publicly trusted certificate, review the proxy's exposure and
client IP handling, and review the CSP reports before enforcing the policy.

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

## API routes and role permissions

The matrix lists allowed methods and roles. Use a Bearer token for protected
routes. Parcel IDs are UUIDs. CLIENT reads are limited to parcels owned by
the signed-in account. OPERATOR and ADMIN can read parcels across clients.

| Method and path | Allowed roles | Scope or operation |
| --- | --- | --- |
| `POST /api/v1/auth/register` | Public | Register a CLIENT. The caller cannot select a role. |
| `POST /api/v1/auth/login` | Public | Sign in with email and password. Returns a 15-minute HS256 Bearer token. |
| `GET /api/me` | CLIENT, OPERATOR, ADMIN | Read the current account and authorities. |
| `GET /api/v1/admin/operators` | ADMIN | List operator accounts. |
| `POST /api/v1/admin/operators` | ADMIN | Create an OPERATOR using the registration fields. |
| `PATCH /api/v1/admin/operators/{username}` | ADMIN | Enable or disable an operator with `{"active": true}` or `{"active": false}`. |
| `GET /api/v1/me/warehouse-address` | CLIENT | Read the current client's code and published warehouse address. The address is null when unpublished. |
| `GET /api/v1/clients/by-code/{code}` | OPERATOR | Read an active client's name and code by exact customer code. |
| `GET /api/v1/parcels` | CLIENT, OPERATOR, ADMIN | List a page of visible parcels, newest first, with optional tracking and status filters. |
| `GET /api/v1/parcels/summary` | CLIENT, OPERATOR, ADMIN | Count visible parcels across all pages and filters. |
| `GET /api/v1/parcels/lookup` | CLIENT, OPERATOR, ADMIN | Read by exact internal `trackingNumber`. |
| `GET /api/v1/parcels/{id}` | CLIENT, OPERATOR, ADMIN | Read parcel details. |
| `GET /api/v1/parcels/{id}/history` | CLIENT, OPERATOR, ADMIN | Read tracking events oldest first. CLIENT responses omit actor usernames. |
| `GET /api/v1/parcels/{id}/label/qr`, `GET /api/v1/parcels/{id}/label/barcode` | CLIENT, OPERATOR, ADMIN | Read the QR or Code 128 PNG. |
| `POST /api/v1/parcels` | CLIENT | Register for the signed-in account using marketplace and external tracking number. |
| `POST /api/v1/parcels/on-behalf` | OPERATOR | Register for an active client. Supply exactly one of `clientCode`, `clientEmail` or `clientUsername`. |
| `GET /api/v1/parcels/{id}/transitions` | OPERATOR | List permitted next statuses. Facility rules still apply. |
| `PUT /api/v1/parcels/{id}/status` | OPERATOR | Change status. Accepts optional `facilityId` and a UUID `Idempotency-Key` header. |
| `PUT /api/v1/parcels/{id}/details` | OPERATOR | Replace operational details on an open parcel. Use null for unassigned values. |
| `PUT /api/v1/parcels/{id}/delivery-price` | OPERATOR, ADMIN | Finalize a charge from a measured weight and route. |
| `GET /api/v1/facilities` | OPERATOR, ADMIN | Operators see active facilities. Admins also see inactive facilities. |
| `POST /api/v1/facilities`, `PUT /api/v1/facilities/{id}` | ADMIN | Create or update warehouses and pickup points. Code and type are fixed after creation. |
| `GET /api/v1/delivery-tariffs`, `POST /api/v1/delivery-tariffs` | ADMIN | List active and inactive tariffs or create a tariff. |
| `PUT /api/v1/delivery-tariffs/{id}` | ADMIN | Update or deactivate a tariff. |
| `POST /api/v1/delivery-tariffs/quote` | CLIENT, OPERATOR, ADMIN | Estimate `{route, weightKg}` using the active tariff. A missing tariff returns 404. |
| `GET /api/v1/notifications`, `GET /api/v1/notifications/unread-count` | CLIENT, OPERATOR, ADMIN | Read the current account's inbox or unread count. |
| `PATCH /api/v1/notifications/{id}/read`, `PATCH /api/v1/notifications/read-all` | CLIENT, OPERATOR, ADMIN | Mark the current account's notifications as read. |
| `GET /actuator/health` | Public | Application health. |
| `GET /actuator/info` | ADMIN | Application information. |
| `GET /swagger-ui.html`, `GET /swagger-ui/**`, `GET /v3/api-docs/**` | Public | OpenAPI and Swagger UI. |
| `GET /`, `GET /index.html`, `GET /register.html`, `GET /assets/**` | Public | Entry pages and static resources such as styles, scripts and images. |

**Error contract**

- **401 `UNAUTHENTICATED`** on protected routes with a missing, invalid or expired token.
- **403 `FORBIDDEN`** when the authenticated role cannot use a method. For example, a CLIENT receives 403 when attempting to change a status, even for their own parcel.
- **404 `NOT_FOUND`** for a missing or out-of-scope parcel on an allowed read. Details, tracking history, exact lookup and labels enforce this rule. The response does not reveal whether a foreign parcel exists.
- **200 with an empty array** if no visible parcels match a list or search. Foreign parcels never affect the results, `X-Has-Next-Page` or the client's summary counters. Notifications are scoped to their recipient as well.

The API error body contains `code`, `message` and `correlationId`. Frontend
menu visibility does not determine server permissions.

## Accounts and access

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
The sign-in page keeps the route on a fresh load or an expired session, and
opens it after checking the new session's role. A manual sign-out clears the
current route. Every card read still checks parcel ownership in the API.
List and card links can include a one-based `page` and a `status`, such as
`/#/parcels?page=2&status=REGISTERED`. Browser Back, Forward and reload restore
these values. Tracking searches stay in the current browser session.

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

A tariff input contains `name`, `route`, `pricePerKg`, `minimumCharge`,
`currency` and `active`.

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

CI also runs navigation in Chromium against the isolated Docker smoke
environment. Repeat that check locally with Docker and Node 24.

```sh
npm ci --prefix src/test/browser
src/test/browser/node_modules/.bin/playwright install chromium
POSTTRACK_RUN_BROWSER_TESTS=1 bash ops/posttrack-runtime-smoke.sh
```

The check covers list filters and pagination, parcel history and direct links,
client ownership, operator status updates and the administrator warehouse form.

## Notification Center

The CLIENT dashboard shows an unread count, recent notifications and a
paginated inbox. Opening a parcel link loads its details. The inbox supports
marking one notification or all notifications as read. Refresh runs roughly
every 30 seconds after the previous request completes and stops on logout.

The inbox returns newest-first `items`, `page`, `size` and `hasNext`. The unread
count returns `unreadCount`. Marking notifications read returns 204. Marking
an unknown or another account's notification returns 404.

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
