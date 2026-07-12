# BalticBazaar FX Rate Audit API Implementation Plan

## Goal

Build a runnable Kotlin/Spring Boot FX audit API backed by PostgreSQL, beginning with a deterministic Docker test-data bootstrap.

## Architecture

Build a package-by-feature modular monolith. A pure Kotlin domain calculator owns financial arithmetic; application services orchestrate timestamp-aware market-rate lookup and idempotent persistence; Spring MVC exposes ingestion and query APIs; Spring Data JDBC and explicit SQL provide predictable PostgreSQL behavior for audit and aggregate queries.

The manually bootstrapped development database and Testcontainers-based automated tests share the same rate orientation and schema constraints but remain independently runnable.

## Technology Stack

- Java 21
- Kotlin
- Gradle Kotlin DSL and Gradle wrapper
- Spring Boot
- Spring Web MVC
- Bean Validation
- Spring Data JDBC
- Flyway
- PostgreSQL
- Jackson Kotlin
- Spring Boot Actuator
- JUnit 5
- MockK and SpringMockK
- AssertJ
- Testcontainers PostgreSQL
- MockMvc
- Detekt
- ktlint or Spotless

## Global Constraints and Assumptions

- PostgreSQL is used for exact `NUMERIC` arithmetic, relational constraints, historical-rate lookup, and grouped summaries.
- Use Spring Data JDBC rather than JPA.
- Applied rates use source-currency units per one target-currency unit.
- `appliedRate = sourceAmount / targetAmount`.
- `spreadPercent = ((appliedRate - marketRate) / marketRate) * 100`.
- Use `BigDecimal` and PostgreSQL `NUMERIC` for financial values; do not use `Double` or `Float`.
- Compare the unrounded spread against thresholds.
- A spread exactly equal to `2.5%` is not flagged; a spread greater than `2.5%` is flagged.
- Severity boundaries are:
  - `GREEN`: spread less than or equal to `1.5%`
  - `YELLOW`: spread greater than `1.5%` and less than or equal to `2.5%`
  - `RED`: spread greater than `2.5%`
- Negative spread is favorable, remains Green, and contributes zero estimated loss.
- Market-rate lookup selects the latest available rate at or before the transaction timestamp.
- Estimated loss is `max(sourceAmount / marketRate - targetAmount, 0)` in the target currency.
- Summary loss totals remain grouped by target currency.
- Use UTC `Instant` and PostgreSQL `TIMESTAMPTZ` for timestamps.
- Reject same-currency conversions and nonpositive amounts.
- Identical duplicate submissions are idempotent.
- Reusing an external transaction ID with different canonical data returns `409 Conflict`.
- Pin compatible dependency/plugin versions and the PostgreSQL Docker image.
- Implement core functionality before optional analytics features.

## Planned Package Structure

- `scripts/` — development database bootstrap, verification, loading, and shutdown.
- `src/main/kotlin/com/yuno/fxaudit/audit/domain/` — pure FX calculations and severity.
- `src/main/kotlin/com/yuno/fxaudit/marketrate/` — currency-pair model and historical-rate lookup.
- `src/main/kotlin/com/yuno/fxaudit/audit/ingest/` — validation, idempotency, persistence, and ingestion API.
- `src/main/kotlin/com/yuno/fxaudit/audit/query/` — flagged, detail, and summary queries.
- `src/main/kotlin/com/yuno/fxaudit/shared/api/` — shared API error responses.
- `src/main/resources/db/migration/` — Flyway migrations and indexes.
- `src/test/` — unit, MVC, PostgreSQL integration, and end-to-end tests.
- `requests/fx-audit.http` — executable API examples.

## Implementation Tasks

### Task 1: Create the Dockerized PostgreSQL test-data bootstrap

Create `scripts/bootstrap-test-data.sh` to:

- Start or safely reuse a pinned PostgreSQL Docker container named `yuno-fx-audit-postgres`.
- Bind PostgreSQL only to the IPv4 loopback interface.
- Wait for PostgreSQL readiness with a bounded timeout.
- Create deterministic market-rate and transaction fixture tables.
- Populate exactly 200 transactions:
  - 140 acceptable
  - 40 borderline
  - 20 suspicious
- Cover PLN→EUR, SEK→EUR, and EUR→PLN.
- Use four fictional PSPs and a fixed 30-day UTC range.
- Include stable threshold fixtures below, at, and above `2.5%`.
- Assert fixture invariants and support idempotent reruns.

### Task 2: Add independent fixture verification and shutdown scripts

Create:

- `scripts/verify-test-data.sh`
- `scripts/stop-test-database.sh`

The verifier must independently check readiness, counts, classifications, currency pairs, PSP coverage, date range, threshold boundaries, uniqueness, positivity, and a deterministic checksum. The shutdown script must affect only the project-owned container and preserve its volume unless explicitly reset.

### Task 3: Scaffold Kotlin and Spring Boot

Create the Gradle wrapper, Kotlin DSL build, version catalog, application entry point, configuration, and smoke test. Add and resolve all runtime, test, formatting, static-analysis, and coverage dependencies. Prove online and offline builds.

### Task 4: Add Flyway database migrations

Create PostgreSQL migrations for:

- Historical market rates
- Persisted audit results
- Query indexes and constraints

Add Testcontainers integration tests for schema shape, numeric precision, timestamps, uniqueness, checks, and indexes.

### Task 5: Implement the pure FX calculator

Implement and test:

- Applied-rate derivation
- Spread calculation
- Strict flag boundary
- Severity classification
- Estimated target-currency loss
- Invalid input handling
- Precision and non-terminating division behavior

### Task 6: Implement historical market-rate lookup

Create the market-rate domain types, provider interface, PostgreSQL adapter, and integration tests. Select the latest rate at or before the transaction timestamp without silently inverting currency pairs.

### Task 7: Implement idempotent audit ingestion

Implement request/response types, canonical SHA-256 payload fingerprinting, persistence, duplicate handling, market-rate orchestration, calculation, and service tests.

### Task 8: Expose ingestion and API errors

Expose `POST /api/v1/audits` and consistent JSON errors. Return:

- `201 Created` for new audits
- `200 OK` for identical replays
- `400 Bad Request` for invalid input
- `422 Unprocessable Entity` when no historical rate is available
- `409 Conflict` for a conflicting duplicate ID

Add MVC and full Testcontainers integration tests.

### Task 9: Implement flagged and detail queries

Expose:

- `GET /api/v1/audits/flagged`
- `GET /api/v1/audits/{transactionId}`

Support deterministic ordering and pagination for flagged results. Return enough detail to reproduce each calculation.

### Task 10: Implement the dynamic summary

Expose `GET /api/v1/audits/summary` and dynamically calculate:

- Total audited transactions
- Flagged count and percentage
- Average spread
- Currency-pair breakdown
- Estimated loss grouped by target currency

### Task 11: Load fixtures through the public API

Create `scripts/load-test-transactions.sh`. Load all 200 fixture transactions through the public ingestion endpoint rather than inserting calculated audit results directly. Prove that rerunning the loader is idempotent and that the summary reports 200 audited and 20 flagged.

### Task 12: Add reviewer documentation and requests

Create:

- `README.md`
- `requests/fx-audit.http`

Document prerequisites, setup, database scripts, build/test commands, API contracts, formulas, assumptions, errors, fixture composition, and executable requests.

### Task 13: Update `CLAUDE.md`

Replace stale empty-repository guidance with verified commands, architecture, data flow, calculation conventions, Flyway ownership, Testcontainers usage, and idempotency rules.

### Task 14: Run final core verification

From a stopped environment:

1. Validate every shell script.
2. Bootstrap and independently verify fixtures twice.
3. Resolve dependencies and run `./gradlew clean check`.
4. Prove an offline test build.
5. Start the application and wait for Actuator health.
6. Load fixtures twice.
7. Exercise all success and error API paths.
8. Independently recalculate selected audit responses.
9. Check dynamic summaries and target-currency loss grouping.
10. Inspect important PostgreSQL query plans.

## Optional Stretch Tasks

Only after core verification passes:

- Severity filtering
- PSP-level comparison
- Daily and weekly spread trends

## Scope Exclusions

Do not add a UI, authentication, Kafka, Redis, microservices, event sourcing, external FX API credentials, dynamic threshold administration, or a cross-currency scalar loss total.
