# Testing

## Local verification

Run `python ci/run-tests.py` from the repository root. Python 3, Java 21, and a
running Docker daemon are required. The Gradle wrapper downloads Gradle if it
is not already cached. On systems where Python is named `python3`, use that
command instead.

The runner starts a disposable database container with a random password and a
dynamically assigned loopback port. The database is the one that
`gradle.properties` selects, PostgreSQL 17 by default.
It runs `clean build` with `TEST_DB_URL`, `TEST_DB_USERNAME`, and
`TEST_DB_PASSWORD` set only for the child process, then checks the Gradle XML
reports for failures, errors, skips, and an empty test suite. The database
container and its anonymous volumes are removed on completion or failure.
The database image can remain in Docker's image cache.

## Other databases

Run `python ci/run-tests.py --database mysql` or `--database mariadb` for MySQL
8.4 or MariaDB 11.8. The same tests run on every database, against the real
server. Only `LegacyUpgradeTest` is limited to PostgreSQL, because the original
migrations supported nothing else. It is excluded from other builds, not
reported as skipped. The runner applies the settings that
[Database](database.md) requires for each database.

No container is configured for SQL Server or Oracle. Provide a disposable
database as described below and run Gradle with `-Pdatabase=sqlserver` or
`-Pdatabase=oracle`.

The suite covers migration from an empty database, rollback and reapplication of
every changeset, concurrent writers, competing workers, duplicate events and
statement counts per request.

## Extended verification

Run `python ci/run-tests.py --all` to run the same Gradle checks,
`ci/verify-chart.py` for Helm lint and template validation, and `ci/run-smoke.py`. Helm must be installed and on
`PATH`. The smoke suite starts and removes its own isolated Compose project,
including PostgreSQL, Redis, Kafka, RabbitMQ, Keycloak, and the API. It checks
the authenticated API and its integrations. Initial image downloads can take
several minutes.

The runner does not remove unrelated containers, networks, or images. Docker
must be available to the current user. If execution is interrupted so abruptly
that cleanup cannot run, identify the container by its
`com.example.starter.test-run` label before removing it and its volumes.

## Existing disposable database

For direct Gradle use, supply a dedicated disposable database via
`TEST_DB_URL`, `TEST_DB_USERNAME`, and `TEST_DB_PASSWORD`, then run
`./gradlew --no-daemon clean build` on Unix or
`.\gradlew.bat --no-daemon clean build` on Windows. The tests write and
delete data, and drop and recreate the schema, so never point them at a shared or production database.
