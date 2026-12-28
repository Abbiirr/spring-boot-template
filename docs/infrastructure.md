# Production infrastructure

This template is a stateless Spring Boot API. The database and the OpenID Connect
issuer are external dependencies; the application does not create either one.
`src/main/resources/application.yml` is the source of truth for the runtime
names below.

## Configuration and secret placement

Set these variables in the deployment environment (do not commit a populated
`.env` file):

| Variable | Classification | Notes |
| --- | --- | --- |
| `DB_URL` | configuration | JDBC URL of the database that the build selects. For PostgreSQL use `sslmode=verify-full` and a CA trust path in production. |
| `DB_USERNAME`, `DB_PASSWORD` | secret | Dedicated application database principal and password. |
| `DB_POOL_SIZE` | configuration | Hikari maximum pool size; default is `10`. Size the sum of all replica pools below the connection budget of the database. |
| `SPRING_DATASOURCE_HIKARI_TRANSACTIONISOLATION` | configuration | Set to `TRANSACTION_READ_COMMITTED` for MySQL and MariaDB. Not needed for other databases. |
| `AUTH_ENABLED` | configuration | Defaults to `true`; see the warning below. |
| `JWT_ISSUER`, `JWT_JWKS_URI`, `JWT_AUDIENCE` | configuration | Required when authentication is enabled. The decoder validates issuer, `exp`, and membership of the configured audience. |
| `SWAGGER_ENABLED` | configuration | Defaults to `false`; enable only behind an appropriate internal/network control. |

For Docker Compose, set `API_IMAGE` and `API_ENV_FILE`; the latter must point
to a protected file containing the variables above. Compose binds port 8080 to
loopback and runs the image read-only. For Kubernetes, put non-sensitive values
in Helm `values.yaml`/the rendered ConfigMap and put `DB_USERNAME` and
`DB_PASSWORD` in the Secret named by `secretName`. Keep secret manifests out of
source control, use an external secret manager where available, and rotate the
database password by updating the Secret and rolling the Deployment. The chart
already fails fast when `DB_URL` or the JWT settings required by enabled auth
are absent.

CI must provide a disposable database through `TEST_DB_URL`,
`TEST_DB_USERNAME`, and `TEST_DB_PASSWORD`; `ci/verify.sh` requires these before
running the Gradle build. Do not reuse production credentials or a production
database for tests.

## Database

PostgreSQL is the default. See [Database](database.md) for other supported databases and
the settings they need. The rest of this section uses PostgreSQL names.

Provision the database separately, in the same private network as the API where
possible. Require TLS certificate verification (`sslmode=verify-full`), provide
the server CA in the image/host trust store, and use a hostname matching the
certificate. Create a database with a dedicated migration owner and a separate runtime role. Grant only
`CONNECT`/schema usage and the table/sequence privileges the application needs;
do not give the runtime role superuser, database-owner, or unrestricted
administrative rights. For a separate release migration job, use a
migration role with DDL rights and keep the runtime role to DML. See [Database](database.md) for provisioning SQL and startup configuration.

Hikari's pool is per replica. Set `DB_POOL_SIZE` so all replicas, migration jobs,
and operational connections remain below PostgreSQL's `max_connections` (leave
headroom for failover and administration); use a pooler such as PgBouncer only
after validating transaction-pooling behavior with this JPA workload.

By default Liquibase runs on application startup from
`db/changelog/master.yaml`, with Hibernate set to `ddl-auto: validate`. Review
and test every ordered changeset and its rollback before release. In a
multi-replica rollout, ensure only one migration process runs at a time (or use
Liquibase's database lock), and deploy backward-compatible schema changes
before code that requires them. Take an automated, encrypted, tested backup
before migrations and retain point-in-time recovery/WAL according to the
environment's RPO. Periodically restore a backup into an isolated database
instance and verify the service can read it.

## Keycloak / external OIDC

Create a dedicated realm (for example `platform`) and a client representing
this API (for example `tasks-api`). Choose the client type and flow according
to the caller:

* **User calls:** use a public client with Authorization Code + PKCE in the
  user-facing application. The API receives an access token for `tasks-api`;
  do not use an ID token as an API credential.
* **Service-to-service calls:** use a confidential client with narrowly scoped
  service-account permissions and the client-credentials flow. Keep the client
  secret in a secret manager and send only its access token to this API.

Configure an audience mapper (or the realm/client scopes equivalent) so the
access token's `aud` claim contains exactly `JWT_AUDIENCE` (`tasks-api` here).
Set `JWT_ISSUER` to the realm issuer URL and `JWT_JWKS_URI` to that realm's
`/protocol/openid-connect/certs` endpoint. The application intentionally uses
the explicit JWKS URI and does not perform login or token issuance. JWKS keys
must be published by Keycloak with overlapping old/new keys during signing-key
rotation; do not pin a single key in the application. Monitor token validation
errors and complete rotation according to Keycloak's documented key lifecycle
and realm/client guidance: [Keycloak Server Administration Guide](https://www.keycloak.org/docs/latest/server_admin/index.html).

The resource server accepts `Authorization: Bearer <access-token>` only (no
cookie sessions). With `AUTH_ENABLED=true`, all non-health endpoints require a
valid signature/key, issuer, expiry, and audience; authorization rules beyond
authentication must be added explicitly for the service's domain. Setting
`AUTH_ENABLED=false` permits every request and is suitable only for controlled
tests or an isolated trusted edge—never use it as a production security
mechanism. Spring's resource-server JWT model and validation behavior are
described in the [Spring Security JWT resource server reference](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).

## Health, rollout, and Swagger

The chart probes `/actuator/health/liveness` and `/actuator/health/readiness`;
readiness includes the database. Preserve the 40-second termination window for
graceful shutdown and use rolling updates only after migrations are compatible.
Expose health through the platform's private probe path, not the public API.

Swagger/OpenAPI endpoints are disabled by default. When `SWAGGER_ENABLED=true`,
`/swagger-ui/**` and `/v3/api-docs/**` are permit-listed by the security chain,
so protect them at the ingress/network layer (or keep them disabled in
production). The generated document advertises bearer JWT authentication when
`AUTH_ENABLED=true`; it does not replace gateway authorization or Keycloak
configuration.

## Optional services

See [Cache](cache.md), [Kafka](kafka.md), [RabbitMQ](rabbitmq.md), [Scheduling](scheduling.md), and [HTTP client](http-client.md) for the feature-specific configuration and failure behavior. The optional Helm values layer enables all examples. Provision their dependencies and supply credentials in the Secret before using it.
