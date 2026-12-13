# PostTrack MVP 1.0

Status: local release candidate. The image is built for local use. The GitHub
Actions workflow must complete successfully on the release commit before publishing.

## What's included

- CLIENT registration, sign-in, parcel registration, owner-scoped search and
  tracking history.
- OPERATOR registration on behalf of clients, facility assignments and
  authorized parcel status updates.
- ADMIN oversight of parcels and facilities, and operator account management.
- Kazakh dashboards, visual delivery progress and chronological tracking events.
- Java 21 application image, PostgreSQL 16, and a local Compose stack.

## Upgrade and startup

Follow the [Docker Compose instructions](README.md#run-with-docker-compose).
Reuse the existing PostTrack PostgreSQL volume and its database credentials.
Flyway validates its migration history at startup. The retired Purchase Requests
API has been removed. Its original table and rows are preserved.

## Scope and release gates

Delivery pricing, payments and external marketplace integrations remain outside
this release. Local verification covers the Maven suite, Docker startup,
role-based API flows, parcel persistence after restart, Swagger and restricted
Actuator endpoints. A release tag and publication require separate approval.
