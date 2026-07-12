# Repository Guidance

## Commands

- `scripts/bootstrap-test-data.sh` and `scripts/verify-test-data.sh`: start and verify deterministic PostgreSQL fixtures.
- `./gradlew clean check`: compile, test, format-check, static analysis, and coverage report.
- `./gradlew bootRun`: start the API on port 8080 using PostgreSQL on loopback port 54329.
- `scripts/load-test-transactions.sh`: load all fixture audits through the public API; reruns are idempotent.
- `scripts/stop-test-database.sh`: stop and preserve data; `--reset` explicitly removes the owned container and volume.

## Architecture

This is a package-by-feature modular monolith. `audit/domain` contains pure `BigDecimal` calculations. `marketrate` resolves the latest exact-orientation historical rate. `audit/ingest` fingerprints canonical requests, orchestrates calculation, and persists idempotently. `audit/query` uses explicit SQL for detail, pagination, and dynamic aggregates. `shared/api` owns stable error JSON. Flyway exclusively owns application tables; fixture scripts own only `*_fixture` tables.

Rates are source units per target unit. Never invert pairs silently. Compare unrounded spread to thresholds; only values strictly above 2.5% are flagged. Use UTC `Instant`. Identical transaction replays return the stored audit, while conflicting reuse returns 409. Estimated-loss summaries must remain grouped by target currency. PostgreSQL integration tests use Testcontainers when Docker discovery is available.
