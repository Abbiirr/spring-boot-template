#!/usr/bin/env bash
set -euo pipefail
set +x

# This test writes application data and requires a dedicated disposable database.
: "${SMOKE_DISPOSABLE_DB:?Set SMOKE_DISPOSABLE_DB=yes for a disposable database}"
[[ "$SMOKE_DISPOSABLE_DB" == yes ]] || { echo "Disposable database acknowledgement required" >&2; exit 1; }
: "${PGHOST:?}" "${PGDATABASE:?}" "${PGUSER:?}" "${PGPASSWORD:?}"
: "${REDIS_HOST:?}" "${KAFKA_BOOTSTRAP_SERVERS:?}" "${RABBIT_HOST:?}"
: "${RABBIT_USERNAME:?}" "${RABBIT_PASSWORD:?}"
for tool in java curl jq psql redis-cli timeout; do
  command -v "$tool" >/dev/null || { echo "Missing $tool" >&2; exit 1; }
done
[[ "$PGDATABASE" =~ ^[a-zA-Z0-9_]+$ && "$PGHOST" =~ ^[a-zA-Z0-9.-]+$ ]] || {
  echo "Use a simple database name and host" >&2; exit 1;
}
export PGPORT="${PGPORT:-5432}" PGCONNECT_TIMEOUT=5
export DB_URL="jdbc:postgresql://$PGHOST:$PGPORT/$PGDATABASE"
export DB_USERNAME="$PGUSER" DB_PASSWORD="$PGPASSWORD"
export REDIS_PORT="${REDIS_PORT:-6379}" RABBIT_PORT="${RABBIT_PORT:-5672}"
export REDISCLI_AUTH="${REDIS_PASSWORD:-}"
export REDIS_ENABLED=true KAFKA_ENABLED=true RABBIT_ENABLED=true JOBS_ENABLED=true AUTH_ENABLED=false
export APP_JOBS_TASK_SNAPSHOT_INITIAL_DELAY_MS=1000 APP_JOBS_TASK_SNAPSHOT_DELAY_MS=2000
port="${SMOKE_PORT:-18080}"
export SERVER_PORT="$port"
jar="${SMOKE_JAR:-build/libs/app.jar}"
[[ -f "$jar" ]] || { echo "Build the JAR first" >&2; exit 1; }
if (echo >"/dev/tcp/127.0.0.1/$port") 2>/dev/null; then
  echo "Smoke port already in use" >&2; exit 1
fi
tmp="$(mktemp -d)"
pid=""
cleanup() {
  if [[ -n "$pid" ]]; then
    kill "$pid" 2>/dev/null || true
    for ((i=0; i<30; i++)); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
    if kill -0 "$pid" 2>/dev/null; then kill -KILL "$pid" 2>/dev/null || true; fi
    wait "$pid" 2>/dev/null || true
  fi
  rm -f "$tmp/app.log" "$tmp/body"
  rmdir "$tmp" 2>/dev/null || true
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
java -Dserver.address=127.0.0.1 -Dapp.jobs.task-snapshot.initial-delay-ms=1000 -Dapp.jobs.task-snapshot.delay-ms=2000 -jar "$jar" >"$tmp/app.log" 2>&1 &
pid=$!
base="http://127.0.0.1:$port"
ready=false
for ((i=0; i<90; i++)); do
  kill -0 "$pid" 2>/dev/null || break
  if curl -fsS --max-time 2 "$base/actuator/health/readiness" >/dev/null 2>&1; then ready=true; break; fi
  sleep 1
done
[[ "$ready" == true ]] || { echo "Application did not become ready; inspect service configuration in a controlled environment" >&2; exit 1; }
request() { curl -fsS --max-time 20 -o "$tmp/body" "$@"; }
sql() { timeout 8s psql -X -qAt -v ON_ERROR_STOP=1 -c "$1" 2>/dev/null; }
redis_get() { timeout 5s redis-cli --raw -h "$REDIS_HOST" -p "$REDIS_PORT" GET "$1" 2>/dev/null; }
eventually() {
  local query="$1"
  for ((j=0; j<45; j++)); do
    if [[ "$(sql "$query")" == 1 ]]; then return 0; fi
    kill -0 "$pid" 2>/dev/null || return 1
    sleep 1
  done
  return 1
}
request -H 'Content-Type: application/json' -d '{"title":"Smoke original"}' "$base/api/v1/tasks"
id="$(jq -er '.id | select(type == "number" and . > 0)' "$tmp/body")"
[[ "$id" =~ ^[0-9]+$ ]]
request "$base/api/v1/tasks/$id"
jq -e '.title == "Smoke original"' "$tmp/body" >/dev/null
key="starter:tasks:v2:{$id}"
[[ "$(redis_get "$key" | jq -r '.title')" == "Smoke original" ]]
request -X PUT -H 'Content-Type: application/json' -d '{"title":"Smoke updated"}' "$base/api/v1/tasks/$id"
[[ -z "$(redis_get "$key")" ]]
request "$base/api/v1/tasks/$id"
jq -e '.title == "Smoke updated"' "$tmp/body" >/dev/null
[[ "$(redis_get "$key" | jq -r '.title')" == "Smoke updated" ]]
# Generate the caller's idempotency key using the OS UUID generator.
event="$(cat /proc/sys/kernel/random/uuid)"
request -H 'Content-Type: application/json' -d "{\"eventId\":\"$event\"}" "$base/api/v1/tasks/$id/snapshot"
eventually "SELECT count(*) FROM task_snapshot_audit WHERE event_id = '$event' AND task_id = $id AND title = 'Smoke updated'"
request -X POST "$base/api/v1/task-notifications/tasks/$id"
notification="$(jq -er '.eventId | select(type == "string")' "$tmp/body")"
[[ "$notification" =~ ^[0-9a-fA-F-]{36}$ ]]
eventually "SELECT count(*) FROM task_notification_receipts WHERE event_id = '$notification' AND task_id = $id"
eventually "SELECT count(*) FROM task_daily_snapshots WHERE snapshot_day = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date AND sampled_task_count BETWEEN 0 AND 1000"
echo "Infrastructure smoke checks passed"
