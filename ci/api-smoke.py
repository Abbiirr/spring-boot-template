#!/usr/bin/env python3
"""Verify the disposable Compose integration stack using only Python's standard library."""
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
BASE = os.getenv("SMOKE_BASE_URL", "").rstrip("/")
COMPOSE = ["docker", "compose", "-f", str(ROOT / "ci/compose.integration.yaml")]
TOKEN = None


def require(name):
    value = os.getenv(name)
    if not value:
        raise RuntimeError(f"Missing {name}")
    return value


def call(path, method="GET", data=None, auth=True, expected=200, request_id=None):
    headers = {}
    if request_id:
        headers["X-Request-ID"] = request_id
    if auth and TOKEN:
        headers["Authorization"] = "Bearer " + TOKEN
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            status, body, response_headers = response.status, response.read(), response.headers
    except urllib.error.HTTPError as exc:
        status, body, response_headers = exc.code, exc.read(), exc.headers
    if request_id and response_headers.get("X-Request-ID") != request_id:
        raise RuntimeError("Request ID was not preserved")
    if status != expected:
        raise RuntimeError(f"{method} {path}: expected {expected}, got {status}")
    return body


def exec_service(service, *args, redis_auth=False):
    options = ["-e", "REDISCLI_AUTH"] if redis_auth else []
    env = os.environ.copy()
    if redis_auth:
        env["REDISCLI_AUTH"] = require("SMOKE_REDIS_PASSWORD")
    result = subprocess.run(COMPOSE + ["exec", "-T", *options, service, *args], cwd=ROOT, env=env,
                            capture_output=True, text=True, timeout=15)
    if result.returncode:
        raise RuntimeError(f"Command failed in service {service}")
    return result.stdout.strip()


def sql(query):
    return exec_service(os.getenv("SMOKE_DB_SERVICE", "postgres"), "sh", "-c",
                        'exec psql -X -qAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"',
                        "sh", query)


def check(condition, label):
    if not condition:
        raise RuntimeError(f"Check failed: {label}")


def wait_for(check, label, seconds=60):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if check():
            return
        time.sleep(1)
    raise RuntimeError(f"Timed out waiting for {label}")


def compose_run(arguments, *, data=None, timeout=30):
    result = subprocess.run(COMPOSE + arguments, cwd=ROOT, input=data, capture_output=True,
                            text=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError("Owned-stack command failed")
    return result.stdout


def owned_failure_checks():
    project = os.getenv("COMPOSE_PROJECT_NAME", "")
    if not re.fullmatch(r"task-smoke-[0-9a-f]{32}", project) or os.getenv("SMOKE_OWNED_PROJECT") != project:
        print("Skipping disruptive checks for externally managed stack")
        return
    marker = "invalid-" + str(uuid.uuid4())
    kafka_bin = "/opt/kafka/bin/"
    compose_run(["exec", "-T", "kafka", kafka_bin + "kafka-console-producer.sh",
                 "--bootstrap-server", "kafka:9092", "--topic", "task-snapshots"],
                data=marker + "\n", timeout=60)
    dead = compose_run(["exec", "-T", "kafka", kafka_bin + "kafka-console-consumer.sh",
                        "--bootstrap-server", "kafka:9092", "--topic", "task-snapshots.DLT",
                        "--from-beginning", "--timeout-ms", "30000", "--max-messages", "1"], timeout=60)
    check(marker in dead, "Kafka dead letter")

    # The management endpoint is reachable only inside the disposable RabbitMQ container.
    rabbit_http = '''
set -eu
auth="$(printf '%s:%s' "$RABBITMQ_DEFAULT_USER" "$RABBITMQ_DEFAULT_PASS" | base64 | tr -d '\n')"
exec wget -q -O - --header="Authorization: Basic $auth" --header="Content-Type: application/json" --post-data="$1" "http://127.0.0.1:15672$2"
'''
    payload = json.dumps({"properties": {}, "routing_key": "task.notification",
                          "payload": marker, "payload_encoding": "string"})
    routed = json.loads(compose_run(["exec", "-T", "rabbitmq", "sh", "-c", rabbit_http,
                                     "sh", payload, "/api/exchanges/%2F/tasks.events/publish"]))
    check(routed.get("routed") is True, "Rabbit malformed message routed")

    def rabbit_dead():
        request = json.dumps({"count": 1, "ackmode": "ack_requeue_false",
                              "encoding": "auto", "truncate": 1024})
        result = json.loads(compose_run(["exec", "-T", "rabbitmq", "sh", "-c", rabbit_http,
                                         "sh", request, "/api/queues/%2F/tasks.notifications.dlq/get"]))
        return any(item.get("payload") == marker for item in result)

    wait_for(rabbit_dead, "Rabbit dead letter")
    try:
        compose_run(["stop", "redis"], timeout=45)
        # A new task avoids any previously cached value while Redis is unavailable.
        task = json.loads(call("/api/v1/tasks", "POST", {"title": "Redis fallback"}, expected=201))
        fallback_id = int(task["id"])
        check(json.loads(call(f"/api/v1/tasks/{fallback_id}"))["title"] == "Redis fallback",
              "database fallback while Redis is down")
        call("/actuator/health/readiness", auth=False)
    finally:
        compose_run(["up", "-d", "--wait", "--wait-timeout", "60", "redis"], timeout=90)
    check(json.loads(call(f"/api/v1/tasks/{fallback_id}"))["title"] == "Redis fallback", "read after Redis recovery")

    def cached_again():
        # The Redis client reconnects with a growing delay. Until then reads use the database and cache nothing.
        call(f"/api/v1/tasks/{fallback_id}")
        cached = exec_service("redis", "redis-cli", "--raw", "GET",
                              f"starter:tasks:v2:{{{fallback_id}}}", redis_auth=True)
        return cached and json.loads(cached)["title"] == "Redis fallback"

    wait_for(cached_again, "cache after recovery")

    # Kafka comes last, because the consumer needs time to rejoin after the restart.
    outage_title = "Broker outage " + str(uuid.uuid4())
    try:
        compose_run(["stop", "kafka"], timeout=45)
        call("/api/v1/tasks", "POST", {"title": outage_title}, expected=201)
        wait_for(lambda: sql(f"""SELECT count(*) FROM task_snapshot_outbox
            WHERE title = '{outage_title}' AND status = 'PENDING' AND attempts > 0""") == "1",
                 "failed publication while Kafka is down")
    finally:
        compose_run(["up", "-d", "--wait", "--wait-timeout", "90", "kafka"], timeout=120)
    wait_for(lambda: sql(f"""SELECT count(*) FROM task_snapshot_outbox o
        JOIN task_snapshot_audit a ON a.event_id = o.event_id
        WHERE o.title = '{outage_title}' AND o.status = 'SENT'""") == "1",
             "outbox publication after Kafka recovery", seconds=120)

def owned_saga_outbox_checks():
    project = os.getenv("COMPOSE_PROJECT_NAME", "")
    if not re.fullmatch(r"task-smoke-[0-9a-f]{32}", project) or os.getenv("SMOKE_OWNED_PROJECT") != project:
        return
    title = "Automatic outbox " + str(uuid.uuid4())
    task = json.loads(call("/api/v1/tasks", "POST", {"title": title}, expected=201))
    task_id = int(task["id"])
    # The event ID comes from the automatic outbox row, never from an explicit publish endpoint.
    wait_for(lambda: sql(f"""SELECT count(*) FROM task_snapshot_outbox o
        JOIN task_snapshot_audit a ON a.event_id = o.event_id
        AND a.task_id = o.task_id AND a.title = o.title
        WHERE o.task_id = {task_id} AND o.title = '{title}' AND o.status = 'SENT'
        AND o.sent_at IS NOT NULL""") == "1", "automatic outbox publication and audit")

    sku = "smoke-" + str(uuid.uuid4())
    request_id = str(uuid.uuid4())
    sql("INSERT INTO saga_credit(id, balance_cents) VALUES (1, 10000) ON CONFLICT (id) DO NOTHING")
    sql(f"INSERT INTO saga_inventory(sku, available) VALUES ('{sku}', 5)")
    balance = int(sql("SELECT balance_cents FROM saga_credit WHERE id = 1"))
    check(balance >= 200, "saga credit available")
    order = json.loads(call("/api/v1/orders", "POST",
                            {"requestId": request_id, "sku": sku, "quantity": 2}, expected=202))
    order_id = str(uuid.UUID(order["id"]))

    def state_is(expected):
        current = json.loads(call(f"/api/v1/orders/{order_id}"))["status"]
        if current in ("FAILED", "MANUAL_REVIEW"):
            raise RuntimeError(f"Saga entered {current}")
        return current == expected

    wait_for(lambda: state_is("COMPLETED"), "completed saga")
    check(sql(f"SELECT available FROM saga_inventory WHERE sku = '{sku}'") == "3", "reserved stock")
    check(int(sql("SELECT balance_cents FROM saga_credit WHERE id = 1")) == balance - 200, "charged credit")
    check(sql(f"SELECT count(*) FROM saga_ledger WHERE order_id = '{order_id}' AND entry_type = 'CHARGE' AND amount_cents = 200") == "1", "single charge")
    call(f"/api/v1/orders/{order_id}/cancel", "POST", expected=202)
    wait_for(lambda: state_is("CANCELLED"), "cancelled saga")
    call(f"/api/v1/orders/{order_id}/cancel", "POST", expected=202)
    check(sql(f"SELECT available FROM saga_inventory WHERE sku = '{sku}'") == "5", "restored stock")
    check(int(sql("SELECT balance_cents FROM saga_credit WHERE id = 1")) == balance, "restored credit")
    check(sql(f"SELECT count(*) FROM saga_ledger WHERE order_id = '{order_id}' AND entry_type = 'REFUND' AND amount_cents = 200") == "1", "single refund")
    check(sql(f"SELECT count(*) FROM saga_reservations WHERE order_id = '{order_id}'") == "0", "released reservation")

def main():
    global TOKEN, BASE
    if require("SMOKE_DISPOSABLE_STACK") != "yes":
        raise RuntimeError("Use a disposable integration stack")
    def published(service, port):
        result = subprocess.run(COMPOSE + ["port", service, str(port)], cwd=ROOT,
                                capture_output=True, text=True, timeout=15, check=True)
        return "http://" + result.stdout.strip().splitlines()[0]

    BASE = BASE or published("api", 8080)
    token_url = os.getenv("SMOKE_TOKEN_URL") or published("keycloak", 8080) + "/realms/integration/protocol/openid-connect/token"
    form = urllib.parse.urlencode({
        "grant_type": "client_credentials",
        "client_id": os.getenv("SMOKE_CLIENT_ID", "integration-service"),
        "client_secret": require("SMOKE_CLIENT_SECRET"),
    }).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(token_url, data=form, headers={"Host": "keycloak:8080"}), timeout=15) as response:
            TOKEN = json.load(response)["access_token"]
    except (OSError, KeyError, ValueError):
        raise RuntimeError("Unable to obtain a Keycloak token") from None

    call("/actuator/health/readiness", auth=False)
    call("/api/v1/tasks/1", auth=False, expected=401, request_id="smoke-unauthorized")
    call("/api/v1/tasks?limit=0", expected=400)
    call("/api/v1/tasks/9223372036854775807", expected=404)
    call("/api/v1/directory/bad!", expected=400)
    call("/api/v1/directory/missing", expected=502)
    call("/v3/api-docs", auth=False)
    call("/swagger-ui/index.html", auth=False)
    entry = json.loads(call("/api/v1/directory/smoke"))
    check(entry["id"] == "smoke" and entry["displayName"] == "Integration directory entry", "directory lookup")
    task = json.loads(call("/api/v1/tasks", "POST", {"title": "Smoke original"}, expected=201))
    task_id = int(task["id"])
    path = f"/api/v1/tasks/{task_id}"
    key = f"starter:tasks:v2:{{{task_id}}}"

    def cache():
        return exec_service(os.getenv("SMOKE_REDIS_SERVICE", "redis"), "redis-cli", "--raw", "GET", key, redis_auth=True)

    check(json.loads(call(path))["title"] == "Smoke original", "initial task")
    check(json.loads(cache())["title"] == "Smoke original", "cache populated")
    call(path, "PUT", {"title": "Smoke updated"})
    check(cache() == "", "cache invalidated")
    check(json.loads(call(path))["title"] == "Smoke updated", "updated task")
    check(json.loads(cache())["title"] == "Smoke updated", "cache refilled")
    call("/api/v1/tasks", "POST", {"title": "Smoke pagination"}, expected=201)
    page = json.loads(call("/api/v1/tasks?limit=1&title=Smoke"))
    check(len(page["items"]) == 1 and page["nextAfter"] is not None, "first page")
    next_page = json.loads(call("/api/v1/tasks?limit=1&title=Smoke&after=" + str(page["nextAfter"])))
    check(len(next_page["items"]) == 1 and next_page["items"][0]["id"] > page["nextAfter"], "next page")
    event = str(uuid.uuid4())
    for _ in range(2):
        call(path + "/snapshot", "POST", {"eventId": event}, expected=202)
    wait_for(lambda: sql(f"SELECT count(*) FROM task_snapshot_audit WHERE event_id = '{event}' AND task_id = {task_id} AND title = 'Smoke updated'") == "1", "Kafka audit")
    notice = json.loads(call(f"/api/v1/task-notifications/tasks/{task_id}", "POST", expected=202))["eventId"]
    notice = str(uuid.UUID(notice))
    wait_for(lambda: sql(f"SELECT count(*) FROM task_notification_receipts WHERE event_id = '{notice}' AND task_id = {task_id}") == "1", "Rabbit receipt")
    wait_for(lambda: sql("SELECT count(*) FROM task_daily_snapshots WHERE snapshot_day = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date AND sampled_task_count BETWEEN 0 AND 1000") == "1", "scheduled snapshot")
    owned_saga_outbox_checks()
    owned_failure_checks()
    print("Authenticated API, Swagger, Redis, Kafka, RabbitMQ and scheduler checks passed")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, AssertionError, subprocess.TimeoutExpired) as exc:
        print(f"Smoke verification failed: {type(exc).__name__}: {exc}", file=sys.stderr)
        sys.exit(1)
