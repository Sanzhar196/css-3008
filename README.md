# PostTrack

## Product
PostTrack provides account registration, parcel registration, owner-scoped tracking
search and facility management. The existing purchase request workflow remains
available to staff during the transition.

## Core item
`RequestId` is the unique identifier of one purchase request. It must not be null or blank.

## Status table
Statuses: `DRAFT`, `APPROVED`, `REJECTED`, `CANCELLED`.

| # | From | To | Result |
| --- | --- | --- | --- |
| 1 | DRAFT | APPROVED | allowed |
| 2 | APPROVED | CANCELLED | allowed |
| 3 | DRAFT | CANCELLED | forbidden |
| 4 | REJECTED | CANCELLED | forbidden |

## Forbidden — why
- **DRAFT → CANCELLED:** a draft was never approved, so there is nothing to cancel. It is rejected or edited instead.
- **REJECTED → CANCELLED:** a rejected request is already closed. Cancelling it again would break the audit history.

## Architecture

```
  dto          client        handler         config
  (JSON later) (HTTP later)  (HTTP week 9)   Application
                                             RequestService (@Service)
       \            \            /                |
        \            \          /           injects Rule
         \            \        /
                     domain
         RequestId  RequestStatus  RequestPolicy
         Rule + TransitionRule + OnlyApprovedCanCancelRule
                     (no Spring, no JPA)
```

Arrows point inward. `domain` never imports `org.springframework`, `java.sql` or `jakarta.persistence`.

## Persistence

PostgreSQL. The table is created by Flyway from
`src/main/resources/db/migration/V1__create_purchase_request.sql`:
surrogate `id uuid`, `UNIQUE business_key`, `CHECK` on status.
Hibernate only validates the schema (`ddl-auto: validate`); it never creates it.

`RequestEntity` and `RequestJpa` live in `persistence`. The service is `@Transactional`.
A duplicate business key becomes the domain error `DuplicateRequest` (unchecked, in `domain`).

| Test | What happens | Rows left |
| --- | --- | --- |
| `secondStatementRollsBack` | one transaction, two inserts, second fails | 0 |
| `secondRequestKeepsTheFirst` | two `register` calls, second fails | 1 |

## Run and test

Use the isolated database and startup commands in [TASKS.md](TASKS.md). Start
the application with the default `dev` profile. The sign-in page is at
[localhost:8082](http://localhost:8082/), and public client signup is at
[localhost:8082/register.html](http://localhost:8082/register.html).

Set a locally generated `POSTTRACK_JWT_SECRET` of at least 32 characters
before starting the app. Maven tests use `POSTTRACK_TEST_JWT_SECRET` and
the separate `posttrack_test` database. The token issuer is `posttrack`.
The browser keeps access tokens in memory.

## Accounts and access

| Route | Permission |
| --- | --- |
| `POST /api/v1/auth/register` | Public. Creates a CLIENT regardless of any role sent in the JSON. |
| `POST /api/v1/auth/login` | Public. Returns a 15-minute HS256 bearer token for an active account. |
| `GET /api/me` | CLIENT, OPERATOR or ADMIN |
| `GET /api/v1/admin/operators` | ADMIN lists operator accounts. |
| `POST /api/v1/admin/operators` | ADMIN creates an OPERATOR using username and password. |
| `PATCH /api/v1/admin/operators/{username}` | ADMIN enables or disables an OPERATOR using `{"active": false}` or `{"active": true}`. |
| Legacy purchase request create and read | OPERATOR or ADMIN |
| Legacy purchase request approve | ADMIN |
| Health, sign-in, registration and springdoc | Public |

Register with a unique username of 3–32 ASCII letters, digits, dots,
underscores or hyphens, starting with a letter or digit. Usernames are
case-insensitive. A password needs at least eight characters and at most
72 UTF-8 bytes. PostgreSQL stores a BCrypt hash. Duplicates return 409 and
invalid input returns 400. Protected routes return 401 for invalid or missing
credentials and 403 for authenticated accounts without access.

For the first ADMIN, supply both `POSTTRACK_ADMIN_USERNAME` and
`POSTTRACK_ADMIN_PASSWORD` before starting the app. The password needs at
least 16 characters and at most 72 UTF-8 bytes. Bootstrap is local configuration
only. It creates one ADMIN if the database has none and never updates an
existing account. If the chosen username belongs to a client, use an unused
username. Once the administrator can sign in, remove both bootstrap variables
from the local environment. Existing credentials remain in PostgreSQL.

Flyway `V2__create_posttrack_account.sql` adds `posttrack_account` and copies
any existing legacy registration accounts as CLIENT, retaining their BCrypt
hashes. Account changes stay in the new table. Disabling an operator invalidates
outstanding tokens. Re-enabling the operator requires signing in again.

## Parcel Management

| Method and route | Access | Purpose |
| --- | --- | --- |
| `POST /api/v1/parcels` | CLIENT | Submit `marketplace` and `externalTrackingNumber` for the signed-in account. |
| `POST /api/v1/parcels/on-behalf` | OPERATOR | Register for an active client using `clientUsername`, `marketplace` and `externalTrackingNumber`. |
| `GET /api/v1/parcels` | CLIENT, OPERATOR, ADMIN | List parcels. Optional `trackingNumber` matches the internal or marketplace number. Clients see only their own rows. |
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
Legacy approvals still use the budget check described below.

The client dashboard derives counts and details from the parcel API. Operators
register on behalf of clients and assign details. Admins can read all parcels,
manage facilities, and continue managing operators.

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

## Downstream

Approval requires a budget check. While holding the existing PostgreSQL row
lock, the application sends one `POST /budget/check` to the configured
`app.downstream.base-url` with JSON fields `requestId` and `businessKey`.
The `RestClient` uses `app.downstream.timeout` for both connect and read
timeouts. Development uses `2s`. The socket timeout test uses `200ms`.

| Budget result | Approval response | Persisted status |
| --- | --- | --- |
| `2xx` | `200 OK` | `APPROVED` |
| Timeout, connection failure, `429`, or `5xx` | `503 DOWNSTREAM`, `downstream unavailable` | Unchanged (`DRAFT`) |
| Other `4xx` | `422 DOWNSTREAM_REJECTED`, `downstream rejected the request` | Unchanged (`DRAFT`) |

A timeout fails the approval. The application does no automatic retry of the
POST. There is no read to retry. An approval of an already `APPROVED` request
returns the saved status as `200 OK` without calling the budget service again.
The row lock serializes concurrent approvals. A fresh attempt after a failure
may check the budget again while the request is still `DRAFT`.

The correlation filter runs before Spring Security. It accepts a valid
`X-Correlation-Id` or generates a UUID and uses that value in the response
header, error JSON, outbound budget request, and MDC. For example, the failure
log for request `purchase-4421` contains `correlationId=purchase-4421` and
`downstream unavailable`. Boot's observed `RestClient` records in-process
metrics. Actuator exposes only `health` and `info`. The `metrics`, `env`,
and `heapdump` routes return `404`.

## Running the backend image

The existing Dockerfile builds the application. The `prod` profile reads
`POSTTRACK_DB_URL`, `POSTTRACK_DB_USER`, `POSTTRACK_DB_PASSWORD`,
`POSTTRACK_JWT_SECRET`, and `APP_DOWNSTREAM_BASEURL` from the runtime
environment. For the local Compose database on Docker Desktop, use
`jdbc:postgresql://host.docker.internal:5434/posttrack` as the JDBC URL.
Public health stays at `/actuator/health`.

The university snapshot and its CI evidence are preserved at [5b9f001](https://github.com/Sanzhar196/css-3008/commit/5b9f001).
