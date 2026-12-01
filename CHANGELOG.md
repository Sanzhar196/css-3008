# Changelog

## Rating 2

- REST: create and read purchase requests with 201, 400, 404, and 409 responses
- Security: JWT login, CLERK and MANAGER roles, 401 and 403 responses
- Config: dev and prod profiles, health and info
- Integration: required budget check before DRAFT → APPROVED, timeout with the row unchanged, correlation ID and failure logging
- Delivery: multi-stage Dockerfile, GitHub Actions verify, local container health 200
- Frozen: bug fixes only until the defense
