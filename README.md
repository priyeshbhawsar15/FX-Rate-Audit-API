# BalticBazaar FX Audit API

Kotlin/Spring Boot API that audits multi-currency settlements against timestamp-aware PostgreSQL market rates.

## Prerequisites

- Java 21
- Docker
- `curl`

## Run

```bash
scripts/bootstrap-test-data.sh
scripts/verify-test-data.sh
./gradlew bootRun
```

In another terminal:

```bash
scripts/load-test-transactions.sh
curl http://localhost:8080/api/v1/audits/summary
```

The database listens only on `127.0.0.1:54329`. Stop it without deleting data using `scripts/stop-test-database.sh`; use `--reset` only when the container and anonymous volume should be removed. Override application connectivity with `DB_URL`, `DB_USER`, and `DB_PASSWORD`, and the loader base URL with `YUNO_FX_AUDIT_API_URL`.

## Calculation

Rates are source-currency units per one target-currency unit. The service calculates:

```text
appliedRate = sourceAmount / targetAmount
spreadPercent = ((appliedRate - marketRate) / marketRate) * 100
estimatedLoss = max(sourceAmount / marketRate - targetAmount, 0)
```

The latest market rate at or before the transaction timestamp is used. Unrounded values determine severity: Green is at most 1.5%, Yellow is above 1.5% through 2.5%, and Red/flagged is strictly above 2.5%. Negative spread is Green with zero estimated loss. Loss totals remain grouped by target currency.

## API

- `POST /api/v1/audits` returns `201` for a new audit and `200` for an identical replay.
- `GET /api/v1/audits/flagged?page=0&size=50` returns deterministically ordered flagged results.
- `GET /api/v1/audits/{transactionId}` returns calculation detail.
- `GET /api/v1/audits/summary` dynamically returns totals, average spread, pair breakdowns, and losses by target currency.

POST fields are `transactionId`, `psp`, `sourceCurrency`, `targetCurrency`, `sourceAmount`, `targetAmount`, and ISO-8601 `transactionTimestamp`. Invalid requests return `400`; an ID reused with different canonical data returns `409`; a missing historical rate returns `422`. Errors use a consistent JSON shape with timestamp, status, code, message, path, and optional field errors. See [`requests/fx-audit.http`](requests/fx-audit.http) for executable examples.

## Verification

```bash
./gradlew clean check
./gradlew test --offline
bash -n scripts/*.sh
```

The deterministic fixture set has 200 transactions across PLN/EUR, SEK/EUR, and EUR/PLN: 140 acceptable, 40 exactly at the 2.5% boundary, and 20 suspicious, spread over 30 fixed UTC days and four fictional PSPs. `scripts/load-test-transactions.sh` sends every transaction through the public API and is idempotent.
