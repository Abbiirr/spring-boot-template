# Feature inventory

The baseline service runs with PostgreSQL and an OIDC issuer. Optional features are disabled by default. The source paths below are relative to `src/main/java/com/example/starter`.

| Feature | Implementation | Guide |
| --- | --- | --- |
| REST API and validation | `task/TaskController`, `task/TaskService` | [Service design](design.md) |
| Authentication and errors | `common/config/SecurityConfiguration`, `common/error` | [Service design](design.md) |
| Persistence and migrations | `task/TaskRepository`, resource changelogs | [Database](database.md) |
| Keyset pagination | `task/query` | [Queries](queries.md) |
| Redis cache | `task/RedisTaskCache` | [Cache](cache.md) |
| Kafka snapshots | `messaging/kafka` | [Kafka](kafka.md) |
| RabbitMQ notifications | `messaging/rabbit` | [RabbitMQ](rabbitmq.md) |
| Scheduled snapshots | `jobs` | [Scheduling](scheduling.md) |
| Directory HTTP client | `integrations/directory` | [HTTP client](http-client.md) |
| OpenAPI | `common/config/OpenApiConfiguration` | [Service design](design.md) |
| Deployment and verification | `deploy/chart`, `ci` | [Deployment](deployment.md), [Smoke tests](smoke.md) |

See [Infrastructure](infrastructure.md) for provisioning and [Dependencies](dependencies.md) for build and runtime dependency guidance.
