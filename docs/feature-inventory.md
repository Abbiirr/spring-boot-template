# Feature inventory

The baseline service runs with a relational database, PostgreSQL by default, and an OIDC issuer. Optional features are disabled by default. Source paths below are relative to `src/main/java/com/example/starter`.

| Feature | Implementation | Guide |
| --- | --- | --- |
| REST API and validation | `task/TaskController`, `task/TaskService` | [Service design](design.md) |
| Authentication and optional scopes | `common/config/SecurityConfiguration` | [Authorization](authorization.md) |
| Request correlation | `common/observability/RequestIdFilter` | [Observability](observability.md) |
| Persistence and optimistic concurrency | `task/Task`, `task/TaskEtags`, resource changelogs | [Concurrency](concurrency.md) |
| Database portability | `common/persistence`, `common/config/ClockConfiguration`, resource changelogs, `gradle.properties` | [Database](database.md) |
| Keyset pagination | `task/query` | [Queries](queries.md) |
| Redis cache | `task/RedisTaskCache` | [Cache](cache.md) |
| Kafka snapshots | `messaging/kafka` | [Kafka](kafka.md) |
| RabbitMQ notifications | `messaging/rabbit` | [RabbitMQ](rabbitmq.md) |
| Scheduled snapshots | `jobs` | [Scheduling](scheduling.md) |
| Directory HTTP client | `integrations/directory` | [HTTP client](http-client.md) |
| Order saga | `saga` | [Saga](saga.md) |
| Transactional outbox | `messaging/outbox` | [Outbox](outbox.md) |
| OpenAPI | `common/config/OpenApiConfiguration` | [Service design](design.md) |
| Deployment and verification | `deploy/chart`, `ci` | [Deployment](deployment.md), [Smoke tests](smoke.md) |

See [Infrastructure](infrastructure.md) for provisioning and [Dependencies](dependencies.md) for build and runtime dependency guidance.
