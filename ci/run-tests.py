#!/usr/bin/env python3
"""Run the full Gradle build against an isolated database container."""
import argparse
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OWNER_LABEL = "com.example.starter.test-run"
USER = "testuser"
DATABASE = "testdb"
# READ COMMITTED is the default of the other databases, and MariaDB needs it for correct conflict handling.
READ_COMMITTED = {"SPRING_DATASOURCE_HIKARI_TRANSACTIONISOLATION": "TRANSACTION_READ_COMMITTED"}
# Each entry names the container settings that carry the user, database and password, and the application
# settings that docs/database.md requires. The case-sensitive collations match PostgreSQL comparison rules.
DATABASES = {
    "postgresql": {
        "image": "postgres:17-alpine", "port": 5432,
        "env": {"POSTGRES_USER": USER, "POSTGRES_DB": DATABASE,
                "POSTGRES_INITDB_ARGS": "--auth-host=scram-sha-256 --auth-local=trust"},
        "password": "POSTGRES_PASSWORD", "client_password": "PGPASSWORD", "args": [],
        "probe": ["psql", "-h", "127.0.0.1", "-U", USER, "-d", DATABASE, "-qAt", "-c", "SELECT 1"],
        "application": {},
    },
    "mysql": {
        "image": "mysql:8.4", "port": 3306,
        "env": {"MYSQL_USER": USER, "MYSQL_DATABASE": DATABASE, "MYSQL_RANDOM_ROOT_PASSWORD": "yes"},
        "password": "MYSQL_PASSWORD", "client_password": "MYSQL_PWD",
        "args": ["--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_as_cs"],
        "probe": ["mysql", "-h", "127.0.0.1", "-u", USER, "-N", "-B", "-e", "SELECT 1", DATABASE],
        "application": READ_COMMITTED,
    },
    "mariadb": {
        "image": "mariadb:11.8", "port": 3306,
        "env": {"MARIADB_USER": USER, "MARIADB_DATABASE": DATABASE, "MARIADB_RANDOM_ROOT_PASSWORD": "yes"},
        "password": "MARIADB_PASSWORD", "client_password": "MYSQL_PWD",
        "args": ["--character-set-server=utf8mb4", "--collation-server=utf8mb4_uca1400_as_cs"],
        "probe": ["mariadb", "-h", "127.0.0.1", "-u", USER, "-N", "-B", "-e", "SELECT 1", DATABASE],
        "application": READ_COMMITTED,
    },
}


def run(command, *, env=None, capture=False, check=True, timeout=120):
    return subprocess.run(command, cwd=ROOT, env=env, check=check, timeout=timeout,
                          text=True, capture_output=capture)


def docker(*args, **kwargs):
    return run(["docker", *args], **kwargs)


def selected_database():
    """Return the database that gradle.properties selects for the project."""
    for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines():
        key, separator, value = line.partition("=")
        if separator and key.strip() == "database":
            return value.strip()
    raise RuntimeError("gradle.properties does not select a database")


def wait_for_database(name, settings, env):
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        # The images start a temporary server without TCP while they initialize, so connect over TCP.
        result = docker("exec", "-e", settings["client_password"], name, *settings["probe"],
                        env=env, capture=True, check=False, timeout=30)
        if result.returncode == 0 and result.stdout.strip() == "1":
            return
        time.sleep(2)
    raise RuntimeError("The database did not become ready")


def verify_reports():
    reports = sorted((ROOT / "build/test-results/test").glob("TEST-*.xml"))
    if not reports:
        raise RuntimeError("No Gradle test reports found")
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    for report in reports:
        suite = ET.parse(report).getroot()
        if suite.tag != "testsuite":
            raise RuntimeError(f"Unexpected report format: {report.name}")
        for field in totals:
            totals[field] += int(suite.attrib[field])
        # Also check individual cases in case a report's counters are inconsistent.
        if any(case.find(tag) is not None for case in suite.iter("testcase")
               for tag in ("failure", "error", "skipped")):
            raise RuntimeError(f"Failed or skipped test in {report.name}")
    print("Gradle test totals: " + ", ".join(f"{key}={value}" for key, value in totals.items()), flush=True)
    if not totals["tests"] or any(totals[key] for key in ("failures", "errors", "skipped")):
        raise RuntimeError("Tests must all pass without skips")


def verify_helm():
    print("Verifying Helm chart", flush=True)
    run([sys.executable, "ci/verify-chart.py"], timeout=600)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--all", action="store_true", help="also verify Helm and run the Docker integration smoke suite")
    parser.add_argument("--database", default=selected_database(),
                        help="database to test: " + ", ".join(DATABASES) + " (default: from gradle.properties)")
    args = parser.parse_args()
    if args.database not in DATABASES:
        parser.error(f"no disposable image is configured for {args.database}. Set TEST_DB_URL, TEST_DB_USERNAME and "
                     "TEST_DB_PASSWORD for a disposable database and run the Gradle build directly")
    if args.all and args.database != "postgresql":
        parser.error("--all includes the smoke suite, whose Compose stack uses PostgreSQL. Run without --all")
    settings = DATABASES[args.database]
    for executable in (["docker", "helm"] if args.all else ["docker"]):
        if not shutil.which(executable):
            raise RuntimeError(f"Missing required executable: {executable}")
    docker("info", capture=True)
    run_id = uuid.uuid4().hex
    name = f"starter-test-{args.database}-{run_id}"
    env = os.environ.copy()
    password = secrets.token_urlsafe(32)
    env.update(settings["env"])
    env[settings["password"]] = env[settings["client_password"]] = password
    try:
        print(f"Starting disposable {settings['image']}", flush=True)
        docker("run", "--detach", "--name", name, "--label", f"{OWNER_LABEL}={run_id}",
               "--publish", f"127.0.0.1::{settings['port']}",
               *(option for key in (*settings["env"], settings["password"]) for option in ("--env", key)),
               settings["image"], *settings["args"], env=env, capture=True, timeout=600)
        wait_for_database(name, settings, env)
        mapping = docker("port", name, f"{settings['port']}/tcp", capture=True).stdout.strip()
        host, port = mapping.rsplit(":", 1)
        if host != "127.0.0.1" or not port.isdigit():
            raise RuntimeError("Unexpected database port mapping")
        env.update(TEST_DB_URL=f"jdbc:{args.database}://127.0.0.1:{port}/{DATABASE}",
                   TEST_DB_USERNAME=USER, TEST_DB_PASSWORD=password, **settings["application"])
        wrapper = "gradlew.bat" if os.name == "nt" else "./gradlew"
        print("Running clean Gradle build", flush=True)
        run([str(ROOT / wrapper), "--no-daemon", f"-Pdatabase={args.database}", "clean", "build"], env=env, timeout=1200)
        verify_reports()
    finally:
        # Inspect the unique ownership label before removing anything, including on a partial run.
        owner = docker("inspect", "--format", '{{ index .Config.Labels "' + OWNER_LABEL + '" }}',
                       name, capture=True, check=False)
        if owner.returncode == 0 and owner.stdout.strip() == run_id:
            print("Removing the disposable database", flush=True)
            docker("rm", "--force", "--volumes", name, capture=True)
        elif owner.returncode == 0:
            raise RuntimeError("Container ownership mismatch; refusing cleanup")
    if args.all:
        verify_helm()
        print("Running Docker integration smoke suite", flush=True)
        run([sys.executable, "ci/run-smoke.py"], timeout=1800)
    print("Verification passed", flush=True)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, ET.ParseError, RuntimeError, subprocess.SubprocessError) as exc:
        # Avoid printing command environments or credentials.
        print(f"Verification failed ({type(exc).__name__}): {exc}", file=sys.stderr)
        sys.exit(1)
