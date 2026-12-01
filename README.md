# Purchase Requests

## Product
We build a purchase request tracker. People track a purchase request (`RequestId`) as it moves through statuses.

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

    docker compose up -d
    mvn -q verify
    mvn spring-boot:run

## Security rules (Lab 5)

Roles: `CLERK` (junior) and `MANAGER` (senior). The locked action is `approve` (DRAFT to APPROVED).

| Action | CLERK | MANAGER | No token |
| --- | --- | --- | --- |
| `POST /api/v1/auth/login` | anyone | anyone | allowed |
| Create and read a purchase request | yes | yes | 401 |
| `POST /api/v1/purchase-requests/{id}/approve` | 403 | yes | 401 |
| `GET /api/me` | yes | yes | 401 |
| `GET /actuator/health` | anyone | anyone | allowed |
| `GET /actuator/env`, `/actuator/metrics`, `/actuator/heapdump` | 404 | 404 | 404 |
| `GET /` and its HTML, CSS, and JavaScript assets | anyone | anyone | allowed |
| springdoc UI and `/v3/api-docs/**` | anyone | anyone | allowed |
| Anything else | 403 | 403 | 401 |

Dev users (profile `dev` only): `clerk` / `clerk-dev` and `manager` / `manager-dev`.

Login returns a 15-minute HS256 Bearer token from `POST /api/v1/auth/login`.
`GET /api/me` reports the authenticated username and authorities. The browser
page is served by Spring Boot at `http://localhost:8080/`; it keeps the token
in memory only. Use the dev credentials above for local review.

The approve endpoint is `POST /api/v1/purchase-requests/{id}/approve`. A
`MANAGER` can move an existing request from `DRAFT` to `APPROVED` after the
required budget check succeeds. The application logs the authenticated username
for a successful transition. A `CLERK` receives 403 and the row stays unchanged.

An unknown route or unsupported API method returns `403 FORBIDDEN` for a
signed-in user and `401 UNAUTHENTICATED` without a token. Reading a missing
purchase request at a valid UUID still returns `404 NOT_FOUND`.

## Optional registration demo

Use this command in place of the regular Lab 5 launch command when you want
registration. It runs login, registration, and the purchase-request API in
one process on port 8080.

```sh
mvn spring-boot:run -Dspring-boot.run.profiles=dev,registration \
  '-Dspring-boot.run.arguments=--server.address=127.0.0.1 --server.port=8080'
```

Open the [login page](http://localhost:8080/) or the
[registration page](http://localhost:8080/register.html).

In this mode, `POST /api/v1/auth/register` accepts `username` and `password`.
It returns `201` with the username and role, `400` for invalid input, or
`409` for an unavailable username. Usernames are case insensitive. The
password must contain at least eight characters and fit in 72 UTF-8 bytes.
Each new account is a `CLERK` and can sign in through the existing page.

Registered accounts and their BCrypt password hashes are stored in PostgreSQL
in `registration.account`. You can sign in after a restart using the same
database and profiles. The registration schema has its own Flyway history. The
default `dev` profile follows the Lab 5 login-only workflow and does not create
or read accounts in this schema. Production also keeps registration disabled.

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

## Local Docker verification

With Docker running, start the existing PostgreSQL service and build the image.
Stop any development process that is using port 8080 before running the
container. Supply `CSS_DB_PASSWORD` and a local `CSS_JWT_SECRET` of at least
32 characters through your shell environment. The database remains on the host.

```sh
docker compose up -d db
docker build -t purchase-requests:local .
docker run --rm --name purchase-requests -p 127.0.0.1:8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e CSS_DB_URL=jdbc:postgresql://host.docker.internal:5432/css \
  -e CSS_DB_USER=css -e CSS_DB_PASSWORD -e CSS_JWT_SECRET \
  -e APP_DOWNSTREAM_BASEURL=http://host.docker.internal:9090 \
  purchase-requests:local
```

In another terminal, verify the HTTP responses and process UID.

```sh
curl -i http://localhost:8080/actuator/health
for endpoint in env metrics heapdump; do
  curl -sS -o /dev/null -w "%{http_code} /actuator/$endpoint\n" \
    "http://localhost:8080/actuator/$endpoint"
done
docker exec purchase-requests id -u
```

Expected results are `200 {"status":"UP"}` for health, `404` for the other
three paths, and UID `10001`. The image contains the Java 21 JRE and one
application JAR. The local Maven run still loads `application-dev.yaml`.

## Lab 6 PR checklist

Suggested PR title: `<Story ID> Lab 6: budget checks, Docker, and CI`.

- [x] Same product and repository. The Downstream section explains the required budget check and status after a failure.
- [x] `RestClient` uses the configured connect and read timeout. Development stays at `2s`.
- [x] Timeout, `429`, and `5xx` map to `503`. Other `4xx` map to `422`. Both exceptions are in `domain` and the row stays unchanged.
- [x] Real socket timeout at `200ms`. Fast `503` and `400` each produce one POST. Repeat approval skips the client.
- [x] The correlation filter precedes security. The header, error body, outbound call, and log share one ID.
- [x] Logs contain `correlationId` and omit the request title, personal data, password, and token on the downstream failure path.
- [x] Only health and info are exposed by Actuator. Local health is `200`; metrics, env, and heapdump are `404`.
- [x] Multi-stage Docker image uses Java 21 JRE, one JAR, and non-root user `app`. Docker ignores local build output and environment files.
- [x] Server port comes from `PORT` with default 8080. The local container uses PostgreSQL through `host.docker.internal`.
- [x] GitHub Actions verifies pushes and PRs using PostgreSQL 16 and Temurin 21.
- [x] [GitHub Actions verify passed](https://github.com/Sanzhar196/css-3008/actions/runs/46560908651) for `d94f9b8` with 70 tests and no failures, errors, or skips.
- [x] Rating 2 and freeze policy documented. Existing API and schema retained.
- [x] Local Maven verification passed, including rollback checks and the Lab 4 response codes. No tracked `target/`.
