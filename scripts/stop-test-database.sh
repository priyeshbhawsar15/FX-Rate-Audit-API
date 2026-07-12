#!/usr/bin/env bash
# Stop the project database, or explicitly reset its container and volume.
set -Eeuo pipefail

readonly CONTAINER_NAME='yuno-fx-audit-postgres'
readonly POSTGRES_IMAGE='postgres:16.4-alpine'
readonly DB_NAME='fx_audit'
readonly DB_USER='fx_audit'

fail() {
  printf 'stop-test-database: %s\n' "$*" >&2
  exit 1
}

reset=false
case "${1:-}" in
  '') ;;
  --reset) reset=true ;;
  -h|--help)
    printf 'Usage: %s [--reset]\n\nWithout options, stop the project database and preserve its data.\n--reset removes the project container and its attached volume.\n' "$0"
    exit 0
    ;;
  *) fail "unknown argument: $1" ;;
esac
(( $# <= 1 )) || fail 'too many arguments'

command -v docker >/dev/null 2>&1 || fail 'required command not found: docker'
docker info >/dev/null 2>&1 || fail 'Docker daemon is unavailable; start Docker and retry'
if ! docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
  printf 'Project database container does not exist; nothing to do.\n'
  exit 0
fi

image="$(docker container inspect --format '{{.Config.Image}}' "$CONTAINER_NAME")"
database="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | sed -n 's/^POSTGRES_DB=//p')"
user="$(docker container inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$CONTAINER_NAME" | sed -n 's/^POSTGRES_USER=//p')"
[[ "$image" == "$POSTGRES_IMAGE" && "$database" == "$DB_NAME" && "$user" == "$DB_USER" ]] ||
  fail "container $CONTAINER_NAME is not the compatible project database; refusing to modify it"

if "$reset"; then
  docker rm --force --volumes "$CONTAINER_NAME" >/dev/null
  printf 'Removed project database container and volume.\n'
elif [[ "$(docker container inspect --format '{{.State.Running}}' "$CONTAINER_NAME")" == 'true' ]]; then
  docker stop "$CONTAINER_NAME" >/dev/null
  printf 'Stopped project database container; data volume preserved.\n'
else
  printf 'Project database container is already stopped; data volume preserved.\n'
fi
