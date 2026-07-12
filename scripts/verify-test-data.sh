#!/usr/bin/env bash
# Independently verify the deterministic FX audit database fixtures.
set -Eeuo pipefail

readonly CONTAINER_NAME='yuno-fx-audit-postgres'
readonly POSTGRES_IMAGE='postgres:16.4-alpine'
readonly DB_NAME='fx_audit'
readonly DB_USER='fx_audit'
readonly DEFAULT_ANCHOR_UTC='2025-01-31T12:00:00Z'
readonly EXPECTED_CHECKSUM='9589ae1d90ce5811a82891ff725bd204'

ANCHOR_UTC="${YUNO_FX_AUDIT_ANCHOR_UTC:-$DEFAULT_ANCHOR_UTC}"

fail() {
  printf 'verify-test-data: %s\n' "$*" >&2
  exit 1
}

command -v docker >/dev/null 2>&1 || fail 'required command not found: docker'
docker info >/dev/null 2>&1 || fail 'Docker daemon is unavailable; start Docker and retry'
docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1 || fail "project container not found: $CONTAINER_NAME"

image="$(docker container inspect --format '{{.Config.Image}}' "$CONTAINER_NAME")"
database="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | sed -n 's/^POSTGRES_DB=//p')"
user="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | sed -n 's/^POSTGRES_USER=//p')"
[[ "$image" == "$POSTGRES_IMAGE" && "$database" == "$DB_NAME" && "$user" == "$DB_USER" ]] ||
  fail "container $CONTAINER_NAME is not the compatible project database"
[[ "$(docker container inspect --format '{{.State.Running}}' "$CONTAINER_NAME")" == 'true' ]] ||
  fail "container $CONTAINER_NAME is not running"
docker exec "$CONTAINER_NAME" pg_isready --quiet --username "$DB_USER" --dbname "$DB_NAME" ||
  fail 'PostgreSQL is not ready'

actual_checksum="$(docker exec -i "$CONTAINER_NAME" psql --no-psqlrc --quiet --tuples-only --no-align \
  --set ON_ERROR_STOP=1 --username "$DB_USER" --dbname "$DB_NAME" --set "anchor_utc=$ANCHOR_UTC" <<'SQL'
SELECT set_config('verify.anchor_utc', :'anchor_utc', false);
DO $$
DECLARE
  anchor_timestamp timestamptz := current_setting('verify.anchor_utc')::timestamptz;
  anchor_date date := (anchor_timestamp AT TIME ZONE 'UTC')::date;
  counts integer[];
BEGIN
  IF (SELECT count(*) FROM transaction_fixture) <> 200 THEN RAISE EXCEPTION 'transaction count is not 200'; END IF;
  IF (SELECT count(*) FROM market_rate_fixture) <> 90 THEN RAISE EXCEPTION 'market-rate count is not 90'; END IF;
  IF (SELECT count(DISTINCT transaction_id) FROM transaction_fixture) <> 200 THEN RAISE EXCEPTION 'transaction IDs are not unique'; END IF;
  IF (SELECT count(DISTINCT psp) FROM transaction_fixture) <> 4
     OR ARRAY(SELECT DISTINCT psp::text FROM transaction_fixture ORDER BY psp::text) <> ARRAY['PSP_ATLAS','PSP_BOREAL','PSP_CIRRUS','PSP_DELTA']::text[]
  THEN RAISE EXCEPTION 'PSP coverage is invalid'; END IF;
  IF ARRAY(SELECT DISTINCT (btrim(source_currency) || '->' || btrim(target_currency))::text FROM transaction_fixture ORDER BY 1)
       <> ARRAY['EUR->PLN','PLN->EUR','SEK->EUR']::text[]
  THEN RAISE EXCEPTION 'transaction currency-pair coverage is invalid'; END IF;
  IF ARRAY(SELECT DISTINCT (btrim(source_currency) || '->' || btrim(target_currency))::text FROM market_rate_fixture ORDER BY 1)
       <> ARRAY['EUR->PLN','PLN->EUR','SEK->EUR']::text[]
  THEN RAISE EXCEPTION 'market-rate currency-pair coverage is invalid'; END IF;
  IF EXISTS (SELECT FROM transaction_fixture WHERE source_amount <= 0 OR settled_amount <= 0 OR source_currency = target_currency)
     OR EXISTS (SELECT FROM market_rate_fixture WHERE market_rate <= 0 OR source_currency = target_currency)
  THEN RAISE EXCEPTION 'positivity or cross-currency invariant failed'; END IF;
  IF (SELECT min(occurred_at) FROM transaction_fixture) <> anchor_timestamp - interval '29 days'
     OR (SELECT max(occurred_at) FROM transaction_fixture) <> anchor_timestamp
     OR (SELECT count(DISTINCT (occurred_at AT TIME ZONE 'UTC')::date) FROM transaction_fixture) <> 30
  THEN RAISE EXCEPTION 'transaction UTC date range is invalid'; END IF;
  IF (SELECT min(rate_date) FROM market_rate_fixture) <> anchor_date - 29
     OR (SELECT max(rate_date) FROM market_rate_fixture) <> anchor_date
     OR (SELECT count(DISTINCT rate_date) FROM market_rate_fixture) <> 30
  THEN RAISE EXCEPTION 'market-rate UTC date range is invalid'; END IF;
  IF EXISTS (
    SELECT FROM (SELECT DISTINCT source_currency, target_currency FROM market_rate_fixture) p
    CROSS JOIN generate_series(anchor_date - 29, anchor_date, interval '1 day') d
    WHERE NOT EXISTS (SELECT FROM market_rate_fixture r WHERE r.source_currency=p.source_currency AND r.target_currency=p.target_currency AND r.rate_date=d::date)
  ) THEN RAISE EXCEPTION 'market-rate date matrix is incomplete'; END IF;

  WITH derived AS (
    SELECT t.expected_fixture_band,
      (t.source_amount / t.settled_amount) / r.market_rate - 1 AS spread
    FROM transaction_fixture t JOIN market_rate_fixture r
      ON r.rate_date=(t.occurred_at AT TIME ZONE 'UTC')::date
     AND r.source_currency=t.source_currency AND r.target_currency=t.target_currency
  )
  SELECT ARRAY[
    count(*) FILTER (WHERE expected_fixture_band='acceptable'),
    count(*) FILTER (WHERE expected_fixture_band='borderline'),
    count(*) FILTER (WHERE expected_fixture_band='suspicious'),
    count(*) FILTER (WHERE spread < 0.025),
    count(*) FILTER (WHERE spread = 0.025),
    count(*) FILTER (WHERE spread > 0.025),
    count(*) FILTER (WHERE (CASE WHEN spread < 0.025 THEN 'acceptable' WHEN spread = 0.025 THEN 'borderline' ELSE 'suspicious' END) <> expected_fixture_band)
  ] INTO counts FROM derived;
  IF counts <> ARRAY[140,40,20,140,40,20,0] THEN RAISE EXCEPTION 'classification/boundary counts invalid: %', counts; END IF;
END $$;

SELECT md5(string_agg(row_text, E'\n' ORDER BY row_text))
FROM (
  SELECT 'R|' || (((current_setting('verify.anchor_utc')::timestamptz AT TIME ZONE 'UTC')::date) - rate_date) || '|' || btrim(source_currency) || '|' || btrim(target_currency) || '|' || market_rate AS row_text FROM market_rate_fixture
  UNION ALL
  SELECT 'T|' || transaction_id || '|' || psp || '|' || extract(epoch FROM (current_setting('verify.anchor_utc')::timestamptz - occurred_at))::bigint || '|' || btrim(source_currency) || '|' || btrim(target_currency) || '|' || source_amount || '|' || settled_amount || '|' || expected_fixture_band FROM transaction_fixture
) fixtures;
SQL
)"; actual_checksum="$(printf '%s\n' "$actual_checksum" | tail -n 1)"

[[ "$actual_checksum" == "$EXPECTED_CHECKSUM" ]] ||
  fail "fixture checksum mismatch: expected $EXPECTED_CHECKSUM, got $actual_checksum"
printf 'Fixture verification passed: transactions=200, rates=90, bands=140/40/20, checksum=%s\n' "$actual_checksum"
