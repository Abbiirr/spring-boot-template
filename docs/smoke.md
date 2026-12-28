# Infrastructure smoke verification

Install Java 21, Python 3, Docker with Compose v2 and a running Docker daemon. From the repository root run

```sh
python ci/run-smoke.py
```

On Windows use `py ci/run-smoke.py` if Python is registered through the launcher. The runner builds `bootJar` using the Gradle wrapper, creates a uniquely named Compose project, waits for service startup and API readiness, runs the checks, and removes its project containers, volumes and locally built image in a finally block. Docker needs network access to pull the test images and Gradle dependencies. The startup and readiness waits have time limits. The runner uses disposable credentials from the checked-in integration fixtures.

The checks cover readiness, unauthenticated rejection, OpenAPI and Swagger, directory success and error responses, task creation and update, pagination, Redis cache invalidation and refill, Kafka deduplication, RabbitMQ receipt and the scheduled daily snapshot. The checks also preserve X-Request-ID on a 401 response. The one-command runner verifies automatic outbox publication through a SENT row and its matching Kafka audit, and completes then cancels a saga while verifying a single charge and refund and restored credit and inventory. It also publishes malformed messages and verifies Kafka dead-letter and RabbitMQ dead-letter handling. It temporarily stops Redis to check database fallback, then stops Kafka to check that the outbox keeps an event and sends it after recovery. Both are restored in a finally block. These disruptive checks require the generated project ownership marker and are skipped for independently managed stacks. Database and Redis checks run through Compose exec. The Keycloak token request uses the internal host header `keycloak:8080` to match the API issuer. The directory fixture shares the API network namespace for its loopback origin.

For an already running integration project, `ci/api-smoke.py` can run independently. Set `COMPOSE_PROJECT_NAME` if the project name differs from the Compose file default. Set `SMOKE_DISPOSABLE_STACK=yes`, `SMOKE_CLIENT_SECRET` and `SMOKE_REDIS_PASSWORD` to match the test fixtures. The runner discovers published API and Keycloak ports. Override `SMOKE_BASE_URL`, `SMOKE_TOKEN_URL`, `SMOKE_CLIENT_ID`, `SMOKE_DB_SERVICE` or `SMOKE_REDIS_SERVICE` as needed. This mode leaves the existing stack and test data in place.

## External services

`bash ci/infra-smoke.sh` also supports a separately provisioned Linux environment without Compose. Build `build/libs/app.jar` first and install Java 21, curl, jq, PostgreSQL client and redis-cli. Set `SMOKE_DISPOSABLE_DB=yes`, `PGHOST`, `PGPORT` (default 5432), `PGDATABASE`, `PGUSER`, `PGPASSWORD`, `REDIS_HOST`, optional `REDIS_PORT` and `REDIS_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`, `RABBIT_HOST`, optional `RABBIT_PORT`, `RABBIT_USERNAME` and `RABBIT_PASSWORD`.

Use a fresh isolated database and dedicated Redis, Kafka and RabbitMQ services. Provision Kafka topics `task-snapshots` and `task-snapshots.DLT`. The runner launches its own loopback-only application with authentication disabled, verifies effects and stops that process on exit. Override `SMOKE_PORT` or `SMOKE_JAR` if needed. The script leaves service data in place for the environment to dispose of.