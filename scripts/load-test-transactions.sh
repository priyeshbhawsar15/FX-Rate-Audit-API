#!/usr/bin/env bash
set -Eeuo pipefail

readonly CONTAINER_NAME='yuno-fx-audit-postgres'
readonly DB_NAME='fx_audit'
readonly DB_USER='fx_audit'
readonly API_URL="${YUNO_FX_AUDIT_API_URL:-http://127.0.0.1:8080}"

command -v docker >/dev/null || { echo 'load-test-transactions: docker is required' >&2; exit 1; }
command -v curl >/dev/null || { echo 'load-test-transactions: curl is required' >&2; exit 1; }
docker exec "$CONTAINER_NAME" pg_isready -q -U "$DB_USER" -d "$DB_NAME" || { echo 'load-test-transactions: database is not ready' >&2; exit 1; }
curl --fail --silent "$API_URL/actuator/health" >/dev/null || { echo "load-test-transactions: API is not healthy at $API_URL" >&2; exit 1; }

docker exec -i "$CONTAINER_NAME" psql -v ON_ERROR_STOP=1 -U "$DB_USER" -d "$DB_NAME" <<'SQL'
INSERT INTO market_rates (source_currency, target_currency, rate, effective_at)
SELECT trim(source_currency), trim(target_currency), market_rate, rate_date::timestamptz
FROM market_rate_fixture
ON CONFLICT (source_currency, target_currency, effective_at) DO UPDATE SET rate = EXCLUDED.rate;
SQL

loaded=0
while IFS= read -r payload; do
  status="$(curl --silent --output /dev/null --write-out '%{http_code}' -H 'Content-Type: application/json' -d "$payload" "$API_URL/api/v1/audits")"
  [[ "$status" == 200 || "$status" == 201 ]] || { echo "load-test-transactions: request $((loaded + 1)) returned HTTP $status" >&2; exit 1; }
  loaded=$((loaded + 1))
done < <(docker exec "$CONTAINER_NAME" psql -At -U "$DB_USER" -d "$DB_NAME" -c "SELECT json_build_object('transactionId', 'fixture-' || transaction_id, 'psp', psp, 'sourceCurrency', trim(source_currency), 'targetCurrency', trim(target_currency), 'sourceAmount', source_amount, 'targetAmount', settled_amount, 'transactionTimestamp', to_char(occurred_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"')) FROM transaction_fixture ORDER BY transaction_id")

[[ "$loaded" == 200 ]] || { echo "load-test-transactions: expected 200 fixtures, loaded $loaded" >&2; exit 1; }
echo "Loaded $loaded transactions through $API_URL/api/v1/audits"
