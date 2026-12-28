#!/usr/bin/env python3
"""Build and verify an isolated, disposable Docker Compose integration project."""
import json
import os
from pathlib import Path
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
COMPOSE = ["docker", "compose", "-f", str(ROOT / "ci/compose.integration.yaml")]


def run(command, env, timeout, capture=False):
    return subprocess.run(command, cwd=ROOT, env=env, timeout=timeout, check=True,
                          text=True, stdout=subprocess.PIPE if capture else subprocess.DEVNULL,
                          stderr=subprocess.PIPE if capture else subprocess.DEVNULL)


def diagnose(env, exc):
    """Report only service state and recognized error categories, never raw logs."""
    print(f"Smoke step failed ({type(exc).__name__})", file=sys.stderr, flush=True)
    detail = " ".join(str(getattr(exc, key, "") or "") for key in ("stdout", "stderr")).lower()
    for pattern, message in (
        ("unhealthy", "A container failed its health check"),
        ("failed to start", "A dependency failed to start"),
        ("port is already allocated", "A host port is already allocated"),
        ("no space left", "Docker ran out of disk space"),
        ("failed to solve", "The API image build failed"),
        ("pull access denied", "An image could not be pulled"),
        ("deadline exceeded", "An operation exceeded its deadline"),
        ("connection refused", "A service refused a connection"),
    ):
        if pattern in detail:
            print(message, file=sys.stderr, flush=True)
    try:
        result = run(COMPOSE + ["ps", "--all", "--format", "json"], env, 20, capture=True)
        output = result.stdout.strip()
        if not output:
            print("No containers created for this project", file=sys.stderr, flush=True)
            return
        # Compose versions emit either a JSON array or one object per line.
        rows = json.loads(output) if output.startswith("[") else [json.loads(line) for line in output.splitlines()]
        for row in rows:
            print(f"  {row.get('Service', '?')}: state={row.get('State', '?')}, "
                  f"health={row.get('Health') or 'n/a'}, exit={row.get('ExitCode', 'n/a')}",
                  file=sys.stderr, flush=True)
    except (OSError, ValueError, subprocess.SubprocessError):
        print("Could not retrieve project service states", file=sys.stderr, flush=True)


def wait_ready(env):
    port = run(COMPOSE + ["port", "api", "8080"], env, 20, capture=True).stdout.strip().splitlines()[0]
    url = "http://" + port + "/actuator/health/readiness"
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(url, timeout=3) as response:
                if response.status == 200:
                    return
        except (OSError, urllib.error.URLError):
            pass
        time.sleep(2)
    raise RuntimeError("API readiness timed out")


def main():
    project = "task-smoke-" + uuid.uuid4().hex
    env = os.environ.copy()
    env["COMPOSE_PROJECT_NAME"] = project
    env["SMOKE_OWNED_PROJECT"] = project
    for name in ("SMOKE_BASE_URL", "SMOKE_TOKEN_URL", "SMOKE_CLIENT_ID",
                 "SMOKE_DB_SERVICE", "SMOKE_REDIS_SERVICE"):
        env.pop(name, None)
    wrapper = "gradlew.bat" if os.name == "nt" else "./gradlew"
    print("Building application JAR", flush=True)
    subprocess.run([str(ROOT / wrapper), "--no-daemon", "bootJar"], cwd=ROOT, env=env, timeout=600, check=True)
    # Read only the disposable fixture credentials used by this Compose project.
    realm = json.loads((ROOT / "ci/fixtures/keycloak/integration-realm.json").read_text(encoding="utf-8"))
    client = next(c for c in realm["clients"] if c["clientId"] == "integration-service")
    config = json.loads(run(COMPOSE + ["config", "--format", "json"], env, 30, capture=True).stdout)
    redis_command = config["services"]["redis"]["command"]
    env["SMOKE_CLIENT_SECRET"] = client["secret"]
    env["SMOKE_REDIS_PASSWORD"] = redis_command[redis_command.index("--requirepass") + 1]
    env["SMOKE_DISPOSABLE_STACK"] = "yes"
    started = False
    try:
        print("Starting isolated integration stack", flush=True)
        started = True
        run(COMPOSE + ["up", "-d", "--build", "--wait", "--wait-timeout", "420"], env, 600, capture=True)
        wait_ready(env)
        print("Running smoke checks", flush=True)
        subprocess.run([sys.executable, str(ROOT / "ci/api-smoke.py")], cwd=ROOT, env=env, timeout=360, check=True)
        print("Infrastructure smoke checks passed", flush=True)
    except (OSError, RuntimeError, subprocess.SubprocessError) as exc:
        diagnose(env, exc)
        raise
    finally:
        if started:
            print("Removing isolated integration stack", flush=True)
            run(COMPOSE + ["down", "--volumes", "--remove-orphans", "--rmi", "local"], env, 120)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, IndexError, StopIteration, RuntimeError,
            subprocess.SubprocessError) as exc:
        print(f"Smoke orchestration failed ({type(exc).__name__}). Run individual steps in a controlled environment for diagnostics.", file=sys.stderr)
        sys.exit(1)
