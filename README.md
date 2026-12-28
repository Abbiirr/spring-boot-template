# Spring Boot service template

Java 21 · Spring Boot 3.5.16 · Gradle 8.14.3 · JPA · Liquibase · PostgreSQL by default · Helm

A stateless REST service with JWT authentication, relational persistence and optional integration examples. The default configuration starts with PostgreSQL and an OIDC issuer. MySQL and MariaDB are also tested, and SQL Server and Oracle are intended but untested. See [Database](docs/database.md) to switch. Redis, Kafka, RabbitMQ, scheduling, the directory client and the order saga are disabled by default. Swagger is disabled by default.

## Start a service

1. Select **Use this template** on GitHub, or copy the source, build files including `gradle.properties`, wrapper, CI and deployment files. Rename the Gradle root project, group and application. Refactor `com.example.starter` in both source sets and keep Application above feature packages.
2. Replace the sample task API, tests and migrations with your domain. Preserve applied migrations in deployed databases. Set the audience, image, release name and database for your environment.
3. Provision the database and configure authentication using [Infrastructure](docs/infrastructure.md). See [Database](docs/database.md) for separate migration and runtime roles.
4. Supply the variables in `.env.example` through your environment or a protected file. Gradle does not automatically load that file. Provide a disposable database using `TEST_DB_URL`, `TEST_DB_USERNAME` and `TEST_DB_PASSWORD` for tests. On Windows run `.\gradlew.bat test bootJar`. On Unix run `./gradlew test bootJar`.
5. Follow [Deployment](docs/deployment.md) for CI, images, Helm and recovery. Review [Service design](docs/design.md) and [Dependencies](docs/dependencies.md) before extending the service.

## Examples and dependencies

| Feature | Enablement | Dependency and behavior |
| --- | --- | --- |
| Task API and queries | Always | Database and Liquibase. POST, GET and PUT at `/api/v1/tasks`; list with `GET /api/v1/tasks?limit=25&after=0&title=example`. See [Queries](docs/queries.md). |
| Redis cache | `REDIS_ENABLED=true` | Redis; task reads fall back to the database on cache errors. See [Cache](docs/cache.md). |
| Kafka snapshots | `KAFKA_ENABLED=true` | Kafka broker, `task-snapshots` and its DLT. POST `/api/v1/tasks/{id}/snapshot` with an `eventId` UUID. See [Kafka](docs/kafka.md). |
| RabbitMQ notifications | `RABBIT_ENABLED=true` | RabbitMQ broker and durable exchanges/queues. POST `/api/v1/task-notifications/tasks/{taskId}`, then GET `/api/v1/task-notifications/{eventId}` for the receipt. See [RabbitMQ](docs/rabbitmq.md). |
| Daily snapshot job | `JOBS_ENABLED=true` | Daily snapshot table. Runs in each enabled replica, and the primary key allows one snapshot per day. See [Scheduling](docs/scheduling.md). |
| Transactional outbox | `OUTBOX_ENABLED=true` with `KAFKA_ENABLED=true` | Persist task snapshot events and dispatch to Kafka. Retries survive a broker outage of about a day. See [Outbox](docs/outbox.md). |
| Order saga | `SAGA_ENABLED=true` | Database-backed order workflow with reservation, charge and compensation. POST `/api/v1/orders`, GET `/api/v1/orders/{id}` and POST `/api/v1/orders/{id}/cancel`. See [Saga](docs/saga.md). |
| Directory client | `DIRECTORY_ENABLED=true` | HTTPS directory endpoint and bearer token. Provides an injectable client and an authenticated lookup endpoint at `/api/v1/directory/{id}`. See [HTTP client](docs/http-client.md). |

Protected endpoints require a valid access token when authentication is enabled. Set `AUTH_SCOPES_ENABLED=true` to require `service.read` for GET/HEAD and `service.write` for other protected methods. Send or inspect `X-Request-ID` to correlate HTTP requests with logs. See [Authorization](docs/authorization.md) and [Observability](docs/observability.md). Task responses include an ETag. Supply it in `If-Match` on PUT to detect stale edits. See [Concurrency](docs/concurrency.md). The list endpoint uses keyset pagination and a case-insensitive literal title filter. Optional examples have different delivery and failure semantics. Review their guides before enabling them.

## Deployment

Use `deploy/production.example.yaml` as a starting point. For an environment with all optional integrations provisioned, layer `deploy/optional.example.yaml` on top. Enable only the features your environment supports. The chart reads a single Kubernetes Secret through `secretName`. It must contain `DB_USERNAME` and `DB_PASSWORD`, plus `RABBIT_USERNAME`, `RABBIT_PASSWORD` and `DIRECTORY_TOKEN` when those features are enabled. Include `REDIS_PASSWORD` if Redis requires it. The optional example uses Kafka SASL over TLS with SCRAM-SHA-512. Supply `SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG` in the Secret and configure trusted CAs for all TLS endpoints. Adjust the mechanism to match your broker. Never commit populated secrets.

```sh
helm template tasks deploy/chart -f deploy/production.example.yaml -f deploy/optional.example.yaml
helm upgrade --install tasks deploy/chart -f deploy/production.example.yaml -f deploy/optional.example.yaml
```

Replace example endpoints and image names before deployment. Provision service certificates and broker permissions first. For Compose, set `API_IMAGE` and `API_ENV_FILE` to a protected runtime environment file path, then run `docker compose up -d`.

Run `python ci/run-tests.py` for a clean Gradle build against a disposable database. Add `--database mysql` or `--database mariadb` to test another database. Run `python ci/run-tests.py --all` for the build, Helm verification and [infrastructure smoke tests](docs/smoke.md) in an isolated Docker Compose project. The full run requires Docker and Helm.

## Status

This is a reference template, not a finished product. Review each optional integration for your environment before you rely on it.

| Area | Verification |
| --- | --- |
| PostgreSQL 17, MySQL 8.4, MariaDB 11.8 | The full test suite runs against a real server of each. |
| Redis, Kafka, RabbitMQ, Keycloak | The smoke suite runs the packaged application against real servers on one machine, without TLS. |
| Helm chart | Linted and rendered. Not installed on a cluster by the automated checks. |
| SQL Server, Oracle | Intended, but never run. |
| TLS and SASL to Redis, Kafka and RabbitMQ, high load, large tables | Not tested. |

## Repository map

| Path | Responsibility |
| --- | --- |
| src/main/java/com/example/starter | Feature packages, infrastructure configuration and common security/errors |
| src/main/resources/db/changelog | Ordered Liquibase migrations |
| src/test | API, security and integration tests |
| ci/run-tests.py, ci/verify.sh | Automated verification entry points |
| Dockerfile, compose.yaml | Package and run the service |
| deploy/chart | Helm chart and environment examples |

See the [Feature inventory](docs/feature-inventory.md) and [Documentation index](docs/references.md) for implementation and operational guides.

## Contributing and license

See [Contributing](CONTRIBUTING.md) and the [Security policy](SECURITY.md). Licensed under the [Apache License 2.0](LICENSE). Bundled third-party files are listed in [Third-party notices](THIRD_PARTY_NOTICES.md).
