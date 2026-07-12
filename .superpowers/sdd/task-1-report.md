# Task 1 Report: Dockerized PostgreSQL test-data bootstrap

## Status

Implemented and verified the database-only fixture bootstrap.

## Files

- Created `scripts/bootstrap-test-data.sh`
- Created this report: `.superpowers/sdd/task-1-report.md`

No application, Gradle, or `PROBLEM_STATEMENT.md` files were modified.

## Decisions

- Used pinned image `postgres:16.4-alpine` and dedicated container name `yuno-fx-audit-postgres`.
- Defaults are local-only port `54329`, database/user `fx_audit`, fixed anchor `2025-01-31T12:00:00Z`, and a bounded 60-second readiness timeout. Supported overrides are `YUNO_FX_AUDIT_PORT`, `YUNO_FX_AUDIT_WAIT_TIMEOUT_SECONDS`, and `YUNO_FX_AUDIT_ANCHOR_UTC`; all are validated before Docker mutation.
- Existing containers are reused only when image, database, user, and mapped host port match; stopped compatible containers are started, and incompatible same-named containers fail without overwrite.
- Fixture tables are recreated by transactional `TRUNCATE` plus deterministic `generate_series` inserts. This deliberately produces the same fixed IDs and values on each run without random input.
- The 30-day market-rate span contains all required directions: `PLN→EUR`, `SEK→EUR`, and `EUR→PLN` (90 rate rows total). Transactions cycle across four PSPs and pairs, with 200 fixed IDs.
- Settled amounts are derived from fixed market rates plus target deviations: 140 acceptable (`<2.5%`), 40 exactly borderline (`=2.5%`), and 20 suspicious (`>2.5%`). Assertions recompute classifications from persisted source/settled amounts and market rates, then compare them with expected fixture bands.
- The script prints connection details only after the seed transaction and all SQL assertions commit; passwords are omitted from the output.

## Exact verification commands and outcomes

1. Syntax:

```bash
bash -n /home/priyesh/Projects/yuno-project/scripts/bootstrap-test-data.sh
```

Outcome: passed (exit 0).

2. Docker bootstrap:

```bash
/home/priyesh/Projects/yuno-project/scripts/bootstrap-test-data.sh
```

Outcome: passed. Reused the compatible running container; transaction committed; output reported `transactions=200, rates=90, PSPs=4`.

3. Required count and derived classification check:

```bash
docker exec -i yuno-fx-audit-postgres psql --tuples-only --no-align --username fx_audit --dbname fx_audit <<'SQL'
SELECT COUNT(*) FROM transaction_fixture;
WITH c AS (
  SELECT CASE WHEN abs((t.settled_amount / t.source_amount) / r.market_rate - 1) < 0.025 THEN 'acceptable' WHEN abs((t.settled_amount / t.source_amount) / r.market_rate - 1) = 0.025 THEN 'borderline' ELSE 'suspicious' END AS band
  FROM transaction_fixture t JOIN market_rate_fixture r ON r.rate_date=(t.occurred_at AT TIME ZONE 'UTC')::date AND r.source_currency=t.source_currency AND r.target_currency=t.target_currency
)
SELECT band, count(*) FROM c GROUP BY band ORDER BY band;
SQL
```

Outcome:

```text
200
acceptable|140
borderline|40
suspicious|20
```

4. Boundary check from persisted values:

```bash
docker exec -i yuno-fx-audit-postgres psql --tuples-only --no-align --username fx_audit --dbname fx_audit <<'SQL'
WITH deviations AS (
  SELECT abs((t.settled_amount / t.source_amount) / r.market_rate - 1) AS d
  FROM transaction_fixture t
  JOIN market_rate_fixture r ON r.rate_date=(t.occurred_at AT TIME ZONE 'UTC')::date
    AND r.source_currency=t.source_currency AND r.target_currency=t.target_currency
)
SELECT count(*) FILTER (WHERE d < 0.025), count(*) FILTER (WHERE d = 0.025), count(*) FILTER (WHERE d > 0.025) FROM deviations;
SQL
```

Outcome: `140|40|20`; values exist below, at, and above the 2.5% threshold.

5. Two-run idempotency/checksum:

```bash
# Compute a deterministic MD5 over all persisted fixture fields.
# Run scripts/bootstrap-test-data.sh again.
# Compute the same MD5 and compare the two values.
```

Outcome: passed; pre- and post-rerun checksums matched: `a147723466cebec445fe7751cd86c9d8`. Counts remained `200/90` (transactions/rates).

6. Self-review:

```bash
git -C /home/priyesh/Projects/yuno-project diff --check
bash -n /home/priyesh/Projects/yuno-project/scripts/bootstrap-test-data.sh
```

Outcome: passed. Reviewed shell error handling, configuration validation, compatible-container checks, readiness diagnostics, transaction boundaries, SQL assertions, and scope.

## Commit

- `78694c9092813d87dc13d675895eba59e308c255` — `feat: add FX audit PostgreSQL fixtures`

The commit contains only `scripts/bootstrap-test-data.sh` and this task report.

## Concerns

- The first bootstrap pulls the pinned PostgreSQL image if it is not already present, so initial execution needs network access to Docker Hub.
- The script intentionally preserves an existing compatible container and its lifecycle; it does not remove the dedicated container after seeding.
