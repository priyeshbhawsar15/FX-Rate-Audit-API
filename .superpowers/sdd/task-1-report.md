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
set -Eeuo pipefail
query_checksum() {
  docker exec -i yuno-fx-audit-postgres psql --tuples-only --no-align --username fx_audit --dbname fx_audit <<'SQL'
SELECT md5(string_agg(row_data, E'\n' ORDER BY row_data))
FROM (
  SELECT transaction_id::text || '|' || psp || '|' || occurred_at::text || '|' || source_currency || '|' || target_currency || '|' || source_amount::text || '|' || settled_amount::text || '|' || expected_fixture_band AS row_data
  FROM transaction_fixture
  UNION ALL
  SELECT 'rate|' || rate_date::text || '|' || source_currency || '|' || target_currency || '|' || market_rate::text
  FROM market_rate_fixture
) rows;
SQL
}
first="$(query_checksum)"
/home/priyesh/Projects/yuno-project/scripts/bootstrap-test-data.sh
second="$(query_checksum)"
[[ "$first" == "$second" ]]
printf 'two_run_checksum=%s\n' "$second"
docker exec yuno-fx-audit-postgres psql --tuples-only --no-align --username fx_audit --dbname fx_audit -c "SELECT (SELECT count(*) FROM transaction_fixture)::text || '/' || (SELECT count(*) FROM market_rate_fixture)::text;"
```

Outcome: passed. Before checksum: `a147723466cebec445fe7751cd86c9d8`; after checksum: `a147723466cebec445fe7751cd86c9d8`; counts remained `200/90` (transactions/rates).

6. Defensive container checks:

```bash
# Compatible running-container reuse is exercised by the normal bootstrap runs.
docker stop yuno-fx-audit-postgres
/home/priyesh/Projects/yuno-project/scripts/bootstrap-test-data.sh
# The script reported "Starting compatible stopped container yuno-fx-audit-postgres..." and completed successfully.
```

Outcome: passed; stopped compatible-container restart works. The script's incompatible-name and occupied-port paths were reviewed statically rather than destructive-testing against unrelated Docker resources, because the task requires preserving them and no disposable conflicting resource was provisioned.

7. Self-review:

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
