# PostTrack in Lab1

- Develop on `feature/posttrack`, based on `5b9f001`. Keep the frozen university branch `codex/lab-6-integration` and its PostgreSQL database intact.
- Use `compose.posttrack.yaml` with `.env.posttrack`. PostTrack development and Maven tests use separate PostgreSQL containers, databases, users, and volumes.
- Keep credentials in the ignored local environment file. Use empty placeholders in the example.
- Preserve applied Flyway migrations. Phase 6 retires the Purchase Requests API and budget check while keeping the original table and all rows. Use new versioned migrations for approved schema changes.
- Reuse Spring Boot, Security, JWT, registration, correlation IDs, Docker, and existing HTML, CSS and JavaScript. Keep later phases gated by approval.
- Run `mvn -q verify` with the isolated PostTrack test database ready. Follow TASKS.md for startup commands. Verify removed routes in MVC and OpenAPI, and check correlation IDs on active routes.
