# PostgreSQL

The template uses PostgreSQL, Spring Data JPA and Liquibase. The task example uses an identity primary key and a non-null title in `src/main/resources/db/changelog/001-tasks.sql`. The root changelog includes it. Hibernate validates the schema on startup. Use migrations for changes.

## Provisioning

Have a database administrator run the following in PostgreSQL. Names are examples. Supply passwords through your approved secret-management process. In psql, `\password role_name` prompts without putting the password in SQL history.

```sql
CREATE ROLE starter_migrator LOGIN;
CREATE ROLE starter_app LOGIN;
CREATE DATABASE starter OWNER starter_migrator;
-- Connect to starter before running the rest.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA starter AUTHORIZATION starter_migrator;
REVOKE CONNECT ON DATABASE starter FROM PUBLIC;
GRANT CONNECT ON DATABASE starter TO starter_migrator, starter_app;
GRANT USAGE ON SCHEMA starter TO starter_app;
ALTER ROLE starter_migrator IN DATABASE starter SET search_path = starter;
ALTER ROLE starter_app IN DATABASE starter SET search_path = starter;
-- After the migration has created tasks, grant access to the objects it uses.
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE starter.tasks TO starter_app;
GRANT USAGE, SELECT ON SEQUENCE starter.tasks_id_seq TO starter_app;
-- Grant only the operations required by enabled examples.
GRANT SELECT, INSERT ON TABLE starter.task_daily_snapshots TO starter_app;
GRANT SELECT, INSERT ON TABLE starter.task_snapshot_audit TO starter_app;
GRANT SELECT, INSERT ON TABLE starter.task_notification_receipts TO starter_app;
```

Run the grants after migration as the object owner or administrator. Grant access to new application tables and sequences explicitly with each migration. Keep Liquibase bookkeeping tables private to the migrator. Restrict grants further for read-only workloads. The application role should not own the schema or have DDL privileges.

The default startup path runs Liquibase with the application datasource. For separate roles, run a controlled migration job with the migrator credentials before deploying, then set `SPRING_LIQUIBASE_ENABLED=false` for the application and use the app credentials in `DB_USERNAME` and `DB_PASSWORD`. Configure the migration job with `DB_URL`, migrator credentials and Liquibase enabled. Never give the runtime the migration secret. Ensure both use the same database and schema.

## Connections and timeouts

`DB_POOL_SIZE` controls Hikari maximum pool size, default 10. Budget connections across all replicas, migration jobs and operators against PostgreSQL capacity. Size from measured concurrency and query latency. Hikari settings such as `spring.datasource.hikari.connection-timeout` are milliseconds and control waiting for a pooled connection. PostgreSQL `statement_timeout` and `lock_timeout` bound server-side work and lock waits. Set appropriate role or transaction limits after measuring real workloads. Align application, ingress and database timeouts. Monitor pool saturation, acquisition latency and slow queries.

## Schema changes

Add a new uniquely identified changeset and include it in `master.yaml`. Preserve applied changesets and their checksums. Test against a restored production-like database and an empty database. Review locks and table rewrites before deploying. For incompatible changes, add the new structure first, deploy compatible code, backfill in bounded batches, then remove old structures after all consumers migrate. Liquibase serializes migrations through its lock table. Investigate a stale lock before releasing it. The sample rollback drops the table and destroys its data. Review each rollback and prefer a forward repair when data has changed.

## Transactions and retries

The template's `TaskService` uses a write transaction for create and a read-only transaction for lookup. Keep transactions short and place the boundary on a Spring-proxied service method. Self-invocation bypasses the proxy. Avoid remote calls while holding database locks. Use unique constraints and idempotency keys for duplicate submissions.

Retry only transient failures such as serialization failures and deadlocks, with bounded attempts and jitter. Retry the entire transaction in a fresh transaction after rollback. Do not blindly retry validation errors or unknown outcomes of non-idempotent operations. For durable delivery, use `FOR UPDATE SKIP LOCKED` and a state transition to claim work, and record retry state for failed payloads. An outbox can commit an event alongside the business change, then deliver after commit. Make consumers idempotent because delivery can repeat.

## Backup and recovery

Agree on recovery point and recovery time objectives. Use managed backups and point-in-time recovery where available, with encrypted storage, restricted access and retention monitoring. For a logical backup, use `pg_dump -Fc` against the authorized database and restore with `pg_restore` into a fresh isolated database. Use secure connection configuration and keep credentials out of command arguments. Verify restored schema, row counts, application queries and Liquibase history. Test recovery regularly, record elapsed time and rehearse switching traffic. Logical dumps alone do not provide point-in-time recovery.

## Tests

`TaskApiTest` uses the test profile and expects `TEST_DB_URL`, `TEST_DB_USERNAME` and `TEST_DB_PASSWORD`. Point them at a disposable PostgreSQL database with migration permissions for the test run. Never use production. Run `./gradlew test` or `gradlew.bat test` on Windows. PostgreSQL Testcontainers can provide isolated integration databases. Exercise migrations from an empty database, upgrades from a prior schema, constraints and concurrent writes. Test runtime grants separately using the app role.
