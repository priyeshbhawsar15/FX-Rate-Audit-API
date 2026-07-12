#!/usr/bin/env bash
# Bootstrap deterministic PostgreSQL fixtures for the FX audit task.
set -Eeuo pipefail

readonly CONTAINER_NAME='yuno-fx-audit-postgres'
readonly POSTGRES_IMAGE='postgres:16.4-alpine'
readonly DB_NAME='fx_audit'
readonly DB_USER='fx_audit'
readonly DB_PASSWORD='fx_audit_local_only'
readonly DEFAULT_PORT='54329'
readonly DEFAULT_TIMEOUT_SECONDS='60'
readonly DEFAULT_ANCHOR_UTC='2025-01-31T12:00:00Z'

PORT="${YUNO_FX_AUDIT_PORT:-$DEFAULT_PORT}"
WAIT_TIMEOUT_SECONDS="${YUNO_FX_AUDIT_WAIT_TIMEOUT_SECONDS:-$DEFAULT_TIMEOUT_SECONDS}"
ANCHOR_UTC="${YUNO_FX_AUDIT_ANCHOR_UTC:-$DEFAULT_ANCHOR_UTC}"

fail() {
  printf 'bootstrap-test-data: %s\n' "$*" >&2
  exit 1
}

on_error() {
  local status=$?
  printf 'bootstrap-test-data: failed at line %s (exit %s)\n' "$1" "$status" >&2
  exit "$status"
}
trap 'on_error $LINENO' ERR

require_command() {
  command -v "$1" >/dev/null 2>&1 || fail "required command not found: $1"
}

validate_configuration() {
  [[ "$PORT" =~ ^[1-9][0-9]{0,4}$ ]] && (( PORT <= 65535 )) || fail 'YUNO_FX_AUDIT_PORT must be an integer from 1 through 65535'
  [[ "$WAIT_TIMEOUT_SECONDS" =~ ^[1-9][0-9]*$ ]] || fail 'YUNO_FX_AUDIT_WAIT_TIMEOUT_SECONDS must be a positive integer'
  [[ "$ANCHOR_UTC" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]] || fail 'YUNO_FX_AUDIT_ANCHOR_UTC must be UTC RFC 3339 (for example 2025-01-31T12:00:00Z)'
  date --utc --date="$ANCHOR_UTC" +%s >/dev/null 2>&1 || fail 'YUNO_FX_AUDIT_ANCHOR_UTC is not a valid UTC timestamp'
}

docker_available() {
  docker info >/dev/null 2>&1 || fail 'Docker daemon is unavailable; start Docker and retry'
}

container_exists() {
  docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1
}

container_is_compatible() {
  local image database user published_port published_ip
  image="$(docker container inspect --format '{{.Config.Image}}' "$CONTAINER_NAME")"
  database="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | grep '^POSTGRES_DB=' | cut -d= -f2-)"
  user="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | grep '^POSTGRES_USER=' | cut -d= -f2-)"
  published_port="$(docker container inspect --format '{{with index .HostConfig.PortBindings "5432/tcp"}}{{(index . 0).HostPort}}{{end}}' "$CONTAINER_NAME")"
  published_ip="$(docker container inspect --format '{{with index .HostConfig.PortBindings "5432/tcp"}}{{(index . 0).HostIp}}{{end}}' "$CONTAINER_NAME")"
  [[ "$image" == "$POSTGRES_IMAGE" && "$database" == "$DB_NAME" && "$user" == "$DB_USER" && "$published_port" == "$PORT" && "$published_ip" == '127.0.0.1' ]]
}

check_container_port_conflict() {
  local conflict
  conflict="$(docker ps -a --filter "publish=$PORT" --format '{{.Names}}' | grep -vx "$CONTAINER_NAME" || true)"
  [[ -z "$conflict" ]] || fail "localhost port $PORT is already published by Docker container(s): $conflict"
}

ensure_container() {
  check_container_port_conflict

  if container_exists; then
    container_is_compatible || fail "existing container $CONTAINER_NAME is incompatible (expected image $POSTGRES_IMAGE, database/user $DB_NAME, and host port $PORT); refusing to overwrite it"
    if [[ "$(docker container inspect --format '{{.State.Running}}' "$CONTAINER_NAME")" != 'true' ]]; then
      printf 'Starting compatible stopped container %s...\n' "$CONTAINER_NAME"
      docker start "$CONTAINER_NAME" >/dev/null
    else
      printf 'Reusing compatible running container %s...\n' "$CONTAINER_NAME"
    fi
    return
  fi

  printf 'Creating container %s from %s...\n' "$CONTAINER_NAME" "$POSTGRES_IMAGE"
  docker run --detach --name "$CONTAINER_NAME" \
    --publish "127.0.0.1:${PORT}:5432" \
    --env "POSTGRES_DB=$DB_NAME" \
    --env "POSTGRES_USER=$DB_USER" \
    --env "POSTGRES_PASSWORD=$DB_PASSWORD" \
    "$POSTGRES_IMAGE" >/dev/null
}

wait_for_postgres() {
  local deadline now
  deadline=$(( $(date +%s) + WAIT_TIMEOUT_SECONDS ))
  printf 'Waiting up to %ss for PostgreSQL readiness...\n' "$WAIT_TIMEOUT_SECONDS"
  while true; do
    if docker exec "$CONTAINER_NAME" pg_isready --quiet --username "$DB_USER" --dbname "$DB_NAME"; then
      return
    fi
    now=$(date +%s)
    if (( now >= deadline )); then
      printf 'PostgreSQL did not become ready. Container state:\n' >&2
      docker container inspect --format '{{json .State}}' "$CONTAINER_NAME" >&2 || true
      printf 'Recent container logs:\n' >&2
      docker logs --tail 100 "$CONTAINER_NAME" >&2 || true
      fail "timed out after ${WAIT_TIMEOUT_SECONDS}s waiting for PostgreSQL"
    fi
    sleep 1
  done
}

seed_fixtures() {
  docker exec -i "$CONTAINER_NAME" psql --set ON_ERROR_STOP=1 --username "$DB_USER" --dbname "$DB_NAME" --set "anchor_utc=$ANCHOR_UTC" <<'SQL'
BEGIN;
SELECT set_config('bootstrap.anchor_utc', :'anchor_utc', true);

CREATE TABLE IF NOT EXISTS market_rate_fixture (
  rate_date date NOT NULL,
  source_currency char(3) NOT NULL,
  target_currency char(3) NOT NULL,
  market_rate numeric(20,12) NOT NULL CHECK (market_rate > 0),
  PRIMARY KEY (rate_date, source_currency, target_currency),
  CHECK (source_currency <> target_currency)
);

CREATE TABLE IF NOT EXISTS transaction_fixture (
  transaction_id integer PRIMARY KEY,
  psp varchar(32) NOT NULL,
  occurred_at timestamptz NOT NULL,
  source_currency char(3) NOT NULL,
  target_currency char(3) NOT NULL,
  source_amount numeric(20,2) NOT NULL CHECK (source_amount > 0),
  settled_amount numeric(20,8) NOT NULL CHECK (settled_amount > 0),
  expected_fixture_band varchar(16) NOT NULL CHECK (expected_fixture_band IN ('acceptable', 'borderline', 'suspicious')),
  CHECK (source_currency <> target_currency)
);

TRUNCATE TABLE transaction_fixture, market_rate_fixture;

WITH pairs(source_currency, target_currency, market_rate) AS (
  VALUES
    ('PLN'::char(3), 'EUR'::char(3), 4.350000000000::numeric),
    ('SEK'::char(3), 'EUR'::char(3), 11.360000000000::numeric),
    ('EUR'::char(3), 'PLN'::char(3), 0.230000000000::numeric)
)
INSERT INTO market_rate_fixture (rate_date, source_currency, target_currency, market_rate)
SELECT ((:'anchor_utc'::timestamptz AT TIME ZONE 'UTC')::date - day_offset), source_currency, target_currency, market_rate
FROM generate_series(0, 29) AS day_offset
CROSS JOIN pairs;

WITH transaction_shape AS (
  SELECT
    id AS transaction_id,
    (ARRAY['PSP_ATLAS', 'PSP_BOREAL', 'PSP_CIRRUS', 'PSP_DELTA'])[((id - 1) % 4) + 1] AS psp,
    (:'anchor_utc'::timestamptz - ((id - 1) % 30) * interval '1 day') AS occurred_at,
    CASE ((id - 1) % 3) WHEN 0 THEN 'PLN'::char(3) WHEN 1 THEN 'SEK'::char(3) ELSE 'EUR'::char(3) END AS source_currency,
    CASE ((id - 1) % 3) WHEN 0 THEN 'EUR'::char(3) WHEN 1 THEN 'EUR'::char(3) ELSE 'PLN'::char(3) END AS target_currency,
    CASE
      -- Make the 2.5% boundary algebraically exact at the stored precisions.
      WHEN id BETWEEN 141 AND 180 AND (id - 1) % 3 = 0
        THEN (4.350000000000 * 1.025 * (800 + 80 * ((id - 141) / 3)))::numeric(20,2)
      WHEN id BETWEEN 141 AND 180 AND (id - 1) % 3 = 1
        THEN (11.360000000000 * 1.025 * (250 + 10 * ((id - 142) / 3)))::numeric(20,2)
      WHEN id BETWEEN 141 AND 180
        THEN (0.230000000000 * 1.025 * (8000 + 40 * ((id - 143) / 3)))::numeric(20,2)
      ELSE (1000 + id * 17)::numeric(20,2)
    END AS source_amount,
    CASE
      WHEN id <= 140 THEN CASE WHEN id = 1 THEN 0.0249::numeric ELSE 0.0100::numeric END
      WHEN id <= 180 THEN 0.0250::numeric
      ELSE CASE WHEN id = 181 THEN 0.0251::numeric ELSE 0.0400::numeric END
    END AS deviation,
    CASE WHEN id <= 140 THEN 'acceptable' WHEN id <= 180 THEN 'borderline' ELSE 'suspicious' END AS expected_fixture_band
  FROM generate_series(1, 200) AS id
), priced AS (
  SELECT s.*, r.market_rate
  FROM transaction_shape s
  JOIN market_rate_fixture r
    ON r.rate_date = (s.occurred_at AT TIME ZONE 'UTC')::date
   AND r.source_currency = s.source_currency
   AND r.target_currency = s.target_currency
)
INSERT INTO transaction_fixture (
  transaction_id, psp, occurred_at, source_currency, target_currency, source_amount, settled_amount, expected_fixture_band
)
SELECT transaction_id, psp, occurred_at, source_currency, target_currency, source_amount,
       round(source_amount / (market_rate * (1 + deviation)), 8), expected_fixture_band
FROM priced;

DO $$
DECLARE
  anchor_date date := (current_setting('bootstrap.anchor_utc')::timestamptz AT TIME ZONE 'UTC')::date;
  tx_count integer;
  rate_count integer;
  psp_count integer;
  pair_count integer;
  rate_pair_count integer;
  acceptable_count integer;
  borderline_count integer;
  suspicious_count integer;
  below_boundary integer;
  exact_boundary integer;
  above_boundary integer;
  label_mismatch_count integer;
BEGIN
  SELECT count(*) INTO tx_count FROM transaction_fixture;
  IF tx_count <> 200 THEN RAISE EXCEPTION 'expected 200 transactions, got %', tx_count; END IF;
  SELECT count(*) INTO rate_count FROM market_rate_fixture;
  IF rate_count <> 90 THEN RAISE EXCEPTION 'expected 90 rates, got %', rate_count; END IF;
  SELECT count(DISTINCT psp) INTO psp_count FROM transaction_fixture;
  IF psp_count <> 4 THEN RAISE EXCEPTION 'expected four PSPs, got %', psp_count; END IF;
  SELECT count(*) INTO pair_count FROM (SELECT DISTINCT source_currency, target_currency FROM transaction_fixture) pairs;
  IF pair_count <> 3 THEN RAISE EXCEPTION 'expected three transaction pairs, got %', pair_count; END IF;
  SELECT count(*) INTO rate_pair_count FROM (SELECT DISTINCT source_currency, target_currency FROM market_rate_fixture) pairs;
  IF rate_pair_count <> 3 THEN RAISE EXCEPTION 'expected exactly three market-rate pairs, got %', rate_pair_count; END IF;
  IF EXISTS (
    SELECT 1
    FROM (VALUES ('PLN'::char(3), 'EUR'::char(3)), ('SEK'::char(3), 'EUR'::char(3)), ('EUR'::char(3), 'PLN'::char(3))) AS required(source_currency, target_currency)
    WHERE NOT EXISTS (
      SELECT 1 FROM market_rate_fixture r
      WHERE r.source_currency = required.source_currency AND r.target_currency = required.target_currency
    )
  ) THEN RAISE EXCEPTION 'required market-rate pair missing'; END IF;
  IF EXISTS (SELECT 1 FROM transaction_fixture WHERE source_amount <= 0 OR settled_amount <= 0 OR source_currency = target_currency)
     OR EXISTS (SELECT 1 FROM market_rate_fixture WHERE market_rate <= 0 OR source_currency = target_currency)
  THEN RAISE EXCEPTION 'non-positive values or same-currency fixture found'; END IF;
  IF (SELECT min(rate_date) FROM market_rate_fixture) <> anchor_date - 29
     OR (SELECT max(rate_date) FROM market_rate_fixture) <> anchor_date
     OR (SELECT count(DISTINCT rate_date) FROM market_rate_fixture) <> 30
     OR EXISTS (
       SELECT 1
       FROM (SELECT DISTINCT source_currency, target_currency FROM market_rate_fixture) p
       CROSS JOIN generate_series(anchor_date - 29, anchor_date, interval '1 day') AS d(rate_timestamp)
       WHERE NOT EXISTS (
         SELECT 1 FROM market_rate_fixture r
         WHERE r.source_currency = p.source_currency
           AND r.target_currency = p.target_currency
           AND r.rate_date = d.rate_timestamp::date
       )
     )
  THEN RAISE EXCEPTION 'market-rate UTC date span is not a complete 30-day matrix ending at anchor'; END IF;
  IF (SELECT count(*) FROM transaction_fixture) <> (SELECT count(DISTINCT transaction_id) FROM transaction_fixture)
  THEN RAISE EXCEPTION 'transaction IDs are not unique'; END IF;

  WITH classified AS (
    SELECT t.transaction_id,
      (t.source_amount / t.settled_amount) / r.market_rate - 1 AS deviation,
      CASE
        WHEN (t.source_amount / t.settled_amount) / r.market_rate - 1 < 0.025 THEN 'acceptable'
        WHEN (t.source_amount / t.settled_amount) / r.market_rate - 1 = 0.025 THEN 'borderline'
        ELSE 'suspicious'
      END AS derived_band
    FROM transaction_fixture t
    JOIN market_rate_fixture r ON r.rate_date = (t.occurred_at AT TIME ZONE 'UTC')::date
      AND r.source_currency = t.source_currency AND r.target_currency = t.target_currency
  )
  SELECT count(*) FILTER (WHERE derived_band = 'acceptable'),
         count(*) FILTER (WHERE derived_band = 'borderline'),
         count(*) FILTER (WHERE derived_band = 'suspicious'),
         count(*) FILTER (WHERE deviation < 0.025),
         count(*) FILTER (WHERE deviation = 0.025),
         count(*) FILTER (WHERE deviation > 0.025),
         count(*) FILTER (WHERE derived_band <> t.expected_fixture_band)
    INTO acceptable_count, borderline_count, suspicious_count, below_boundary, exact_boundary, above_boundary, label_mismatch_count
  FROM classified c
  JOIN transaction_fixture t USING (transaction_id);
  IF acceptable_count <> 140 OR borderline_count <> 40 OR suspicious_count <> 20 THEN
    RAISE EXCEPTION 'derived classification counts must be 140/40/20, got %/%/%', acceptable_count, borderline_count, suspicious_count;
  END IF;
  IF below_boundary < 1 OR exact_boundary <> 40 OR above_boundary < 1 THEN
    RAISE EXCEPTION 'missing below/exact/above 2.5%% boundary fixtures (%/%/%)', below_boundary, exact_boundary, above_boundary;
  END IF;
  IF label_mismatch_count <> 0 THEN
    RAISE EXCEPTION 'stored amount classification does not match fixture band for % transactions', label_mismatch_count;
  END IF;
END $$;

COMMIT;
SQL
}

print_summary() {
  printf 'Fixture database ready. JDBC: jdbc:postgresql://localhost:%s/%s (user=%s; password omitted)\n' "$PORT" "$DB_NAME" "$DB_USER"
  printf 'psql: psql "host=localhost port=%s dbname=%s user=%s" (password omitted)\n' "$PORT" "$DB_NAME" "$DB_USER"
  docker exec "$CONTAINER_NAME" psql --tuples-only --no-align --username "$DB_USER" --dbname "$DB_NAME" -c "SELECT 'fixtures: transactions=' || (SELECT count(*) FROM transaction_fixture) || ', rates=' || (SELECT count(*) FROM market_rate_fixture) || ', PSPs=' || (SELECT count(DISTINCT psp) FROM transaction_fixture);"
}

main() {
  require_command docker
  require_command date
  validate_configuration
  docker_available
  ensure_container
  wait_for_postgres
  seed_fixtures
  print_summary
}

main "$@"
