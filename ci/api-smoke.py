#!/usr/bin/env python3
"""Verify the disposable Compose integration stack using only Python's standard library."""
import json
import os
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


def call(path, method="GET", data=None, auth=True, expected=200):
    headers = {}
    if auth and TOKEN:
        headers["Authorization"] = "Bearer " + TOKEN
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            status, body = response.status, response.read()
    except urllib.error.HTTPError as exc:
        status, body = exc.code, exc.read()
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

    call("/api/v1/tasks/1", auth=False, expected=401)
    call("/v3/api-docs", auth=False)
    call("/swagger-ui/index.html", auth=False)
    entry = json.loads(call("/api/v1/directory/smoke"))
    check(entry["id"] == "smoke" and entry["displayName"] == "Integration directory entry", "directory lookup")
    task = json.loads(call("/api/v1/tasks", "POST", {"title": "Smoke original"}, expected=201))
    task_id = int(task["id"])
    path = f"/api/v1/tasks/{task_id}"
    key = f"starter:tasks:v1:{{{task_id}}}"

    def cache():
        return exec_service(os.getenv("SMOKE_REDIS_SERVICE", "redis"), "redis-cli", "--raw", "GET", key, redis_auth=True)

    check(json.loads(call(path))["title"] == "Smoke original", "initial task")
    check(json.loads(cache())["title"] == "Smoke original", "cache populated")
    call(path, "PUT", {"title": "Smoke updated"})
    check(cache() == "", "cache invalidated")
    check(json.loads(call(path))["title"] == "Smoke updated", "updated task")
    check(json.loads(cache())["title"] == "Smoke updated", "cache refilled")
    event = str(uuid.uuid4())
    for _ in range(2):
        call(path + "/snapshot", "POST", {"eventId": event}, expected=202)
    wait_for(lambda: sql(f"SELECT count(*) FROM task_snapshot_audit WHERE event_id = '{event}' AND task_id = {task_id} AND title = 'Smoke updated'") == "1", "Kafka audit")
    notice = json.loads(call(f"/api/v1/task-notifications/tasks/{task_id}", "POST", expected=202))["eventId"]
    notice = str(uuid.UUID(notice))
    wait_for(lambda: sql(f"SELECT count(*) FROM task_notification_receipts WHERE event_id = '{notice}' AND task_id = {task_id}") == "1", "Rabbit receipt")
    wait_for(lambda: sql("SELECT count(*) FROM task_daily_snapshots WHERE snapshot_day = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date AND sampled_task_count BETWEEN 0 AND 1000") == "1", "scheduled snapshot")
    print("Authenticated API, Swagger, Redis, Kafka, RabbitMQ and scheduler checks passed")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, AssertionError, subprocess.TimeoutExpired) as exc:
        print(f"Smoke verification failed: {type(exc).__name__}: {exc}", file=sys.stderr)
        sys.exit(1)