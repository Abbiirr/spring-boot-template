# Database

The service uses Spring Data JPA, Hibernate and Liquibase. PostgreSQL is the default. Liquibase is the only source of the schema, and Hibernate validates it at startup without changing it.

## Supported databases

| Database | `database` | Status |
| --- | --- | --- |
| PostgreSQL 17 | `postgresql` | Default. Full test suite, upgrade tests and infrastructure smoke suite. |
| MySQL 8.4 | `mysql` | Full test suite, except tests of the upgrade from the original PostgreSQL migrations. |
| MariaDB 11.8 | `mariadb` | Same as MySQL. |
| SQL Server | `sqlserver` | Intended, not tested. The changelog renders to SQL Server DDL. Nothing has run against a server. |
| Oracle | `oracle` | Intended, not tested. The changelog renders to Oracle DDL. Nothing has run against a server. |

Run the suite against SQL Server or Oracle, and against any other version, before relying on it. See [Testing](testing.md).

## Switch the database

1. Set `database` in `gradle.properties`. The build packages only that JDBC driver. Use `-Pdatabase=mysql` to override it for one build.
2. Set `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`. Hibernate detects the dialect from the connection, so do not configure one.
3. Apply the settings below.
4. Start with an empty database. Moving existing data between database products is a separate migration that this template does not cover.

| Database | `DB_URL` | Required settings |
| --- | --- | --- |
| PostgreSQL | `jdbc:postgresql://host:5432/tasks` | None. |
| MySQL | `jdbc:mysql://host:3306/tasks` | Character set `utf8mb4` with a case-sensitive collation such as `utf8mb4_0900_as_cs`. READ COMMITTED is recommended. |
| MariaDB | `jdbc:mariadb://host:3306/tasks` | Character set `utf8mb4` with a case-sensitive collation such as `utf8mb4_uca1400_as_cs`. READ COMMITTED is required. |
| SQL Server | `jdbc:sqlserver://host:1433;databaseName=tasks` | A case-sensitive collation. Consider `READ_COMMITTED_SNAPSHOT` to reduce blocking. |
| Oracle | `jdbc:oracle:thin:@//host:1521/service` | Oracle 12.2 or later, for the length of the constraint names. |

Set the isolation level with `SPRING_DATASOURCE_HIKARI_TRANSACTIONISOLATION=TRANSACTION_READ_COMMITTED`. MySQL and MariaDB default to REPEATABLE READ. At that level MariaDB 11.8 rejects concurrent updates with "Record has changed since last read", which the application does not translate into a conflict response.

The MariaDB driver logs every rejected duplicate key as a warning, although idempotent inserts expect them. Set `LOGGING_LEVEL_ORG_MARIADB_JDBC=ERROR` to hide these messages.

Write Hikari variables without underscores inside a property name, for example `SPRING_DATASOURCE_HIKARI_CONNECTIONTIMEOUT`. Spring Boot reads `..._CONNECTION_TIMEOUT` as a nested property, opens a connection while binding it and then rejects settings such as the isolation level.

## Persistence conventions

- Use entities with Spring Data repositories. Prefer derived queries. Use the Criteria API for optional filters. Do not add JPQL strings or native SQL.
- Let one statement decide a race. Insert first and let a primary or unique key reject duplicates, or read the row with a pessimistic lock, decide in the entity and write in the same transaction. Do not decide on a row that you read without a lock. Search for candidates by ID only, because a locking read does not refresh an entity that is already loaded.
- Extend `AssignedIdEntity` when the identifier comes from outside, such as an event ID. Saving a new instance then always inserts instead of overwriting an existing row.
- Handle a duplicate key outside the transaction that failed. PostgreSQL rejects further statements in it.
- Take the current time from the injected `Clock`. It uses UTC and microseconds, which every supported database stores exactly. Clocks of all replicas must be synchronized, because leases, retries and the snapshot day depend on them.
- Use `${type.uuid}`, `${type.instant}` and `${type.text}` for those column types in changelogs. Name every constraint and index.
- Match text with `locate` and `lower`. LIKE wildcards and escaping differ between databases.

Two places depend on the database:

- `SagaOrderRepository` asks Hibernate to skip locked rows. Hibernate generates the syntax for the dialect. A database without that feature waits for the lock instead, and the result is still correct.
- Check constraints use Liquibase `sql` changes, because Liquibase open source has no change type for them. The statements are standard `ALTER TABLE ... ADD CONSTRAINT ... CHECK`.

## Portability limits

- Case-insensitive title filtering uses the database's `lower` function and collation, so results for some non-English letters can differ.
- Oracle stores an empty string as NULL. A non-null text column therefore rejects empty text there.
- PostgreSQL rejects the character U+0000 in text. Other databases accept it.
- The infrastructure smoke suite, its Compose stack and the provisioning SQL below use PostgreSQL.

## Provisioning PostgreSQL

Have a database administrator run the following. Names are examples. Supply passwords through your approved secret-management process. In psql, `\password role_name` prompts without putting the password in SQL history. For another database, create equivalent migration and runtime accounts with the same table privileges.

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
GRANT SELECT, INSERT, UPDATE ON TABLE starter.tasks TO starter_app;
GRANT USAGE, SELECT ON SEQUENCE starter.tasks_id_seq TO starter_app;
-- Grant only the operations required by enabled examples.
GRANT SELECT, INSERT ON TABLE starter.task_daily_snapshots TO starter_app;
GRANT SELECT, INSERT ON TABLE starter.task_snapshot_audit TO starter_app;
GRANT SELECT, INSERT ON TABLE starter.task_notification_receipts TO starter_app;
GRANT SELECT, UPDATE ON TABLE starter.saga_inventory, starter.saga_credit TO starter_app;
GRANT SELECT, INSERT, UPDATE ON TABLE starter.saga_orders TO starter_app;
GRANT SELECT, INSERT, DELETE ON TABLE starter.saga_reservations TO starter_app;
GRANT SELECT, INSERT ON TABLE starter.saga_ledger TO starter_app;
GRANT SELECT, INSERT, UPDATE ON TABLE starter.task_snapshot_outbox TO starter_app;
```

Run the grants after migration as the object owner or administrator. Grant access to new application tables and sequences explicitly with each migration. Keep Liquibase bookkeeping tables private to the migrator. The grants shown include the optional saga and outbox tables because the root changelog creates them even when features are disabled. Seed saga inventory and credit through a controlled administrative process. The runtime role cannot insert these seed records. See [Saga](saga.md), [Outbox](outbox.md) and [Concurrency](concurrency.md). Restrict grants further for read-only workloads. The application role should not own the schema or have DDL privileges.

The default startup path runs Liquibase with the application datasource. For separate roles, run a controlled migration job with the migrator credentials before deploying, then set `SPRING_LIQUIBASE_ENABLED=false` for the application and use the app credentials in `DB_USERNAME` and `DB_PASSWORD`. Configure the migration job with `DB_URL`, migrator credentials and Liquibase enabled. Never give the runtime the migration secret. Ensure both use the same database and schema.

## Connections and timeouts

`DB_POOL_SIZE` controls Hikari maximum pool size, default 10. Budget connections across all replicas, migration jobs and operators against database capacity. Size from measured concurrency and query latency. Hikari settings such as `spring.datasource.hikari.connection-timeout` are milliseconds and control waiting for a pooled connection. Server settings, such as `statement_timeout` and `lock_timeout` in PostgreSQL, bound server-side work and lock waits. Set appropriate role or transaction limits after measuring real workloads. Align application, ingress and database timeouts. Monitor pool saturation, acquisition latency and slow queries.

## Schema changes

Changelogs are YAML files under `src/main/resources/db/changelog`, included in order by `master.yaml`. Add a new uniquely identified changeset with standard change types and include it there. Keep one kind of change per changeset, because MySQL, MariaDB and Oracle commit after each DDL statement. Preserve applied changesets and their checksums. Test against a restored production-like database and an empty database. Review locks and table rewrites before deploying. For incompatible changes, add the new structure first, deploy compatible code, backfill in bounded batches, then remove old structures after all consumers migrate. Liquibase serializes migrations through its lock table. Investigate a stale lock before releasing it. The sample rollback drops the table and destroys its data. Review each rollback and prefer a forward repair when data has changed.

### Databases created before the YAML changelogs

Changesets 001 to 007 were first published as PostgreSQL SQL files. The YAML changesets that replace them have new identifiers and a precondition. When the history table contains the original changeset, Liquibase records each replacement as `MARK_RAN` and does not run it. Original history rows and checksums stay unchanged, so do not edit or delete them, and do not run `clearCheckSums`. A database that stopped at an earlier changeset continues from there. No manual step is needed.

`LegacyUpgradeTest` upgrades databases from the original files, which are kept under `src/test/resources/legacy`. An upgraded database keeps two harmless differences from a new one: unused timestamp defaults, and partial indexes where a new database has composite indexes.

Back up before upgrading. To return to the previous application version, deploy it again. It runs on the upgraded schema.

**Do not run a Liquibase rollback of changesets 001 to 007 on an upgraded database.** Liquibase also rolls back changesets marked `MARK_RAN`. That drops the tables and their data but leaves the original history rows, so later runs do not create the tables again. Restore a backup instead. Databases created from the YAML changelogs are not affected.

## Transactions and retries

The template's `TaskService` uses a write transaction for create and a read-only transaction for lookup. Keep transactions short and place the boundary on a Spring-proxied service method. Self-invocation bypasses the proxy. Avoid remote calls while holding database locks. Use unique constraints and idempotency keys for duplicate submissions. Task versions and conditional updates are described in [Concurrency](concurrency.md).

Retry only transient failures such as serialization failures and deadlocks, with bounded attempts and jitter. Retry the entire transaction in a fresh transaction after rollback. Do not blindly retry validation errors or unknown outcomes of non-idempotent operations. For durable delivery, claim work with a conditional update that records an owner and a lease, and record retry state for failed payloads. An outbox can commit an event alongside the business change, then deliver after commit. Make consumers idempotent because delivery can repeat.

## Backup and recovery

Agree on recovery point and recovery time objectives. Use managed backups and point-in-time recovery where available, with encrypted storage, restricted access and retention monitoring. For a logical backup, use `pg_dump -Fc` against the authorized database and restore with `pg_restore` into a fresh isolated database. Use secure connection configuration and keep credentials out of command arguments. Verify restored schema, row counts, application queries and Liquibase history. Test recovery regularly, record elapsed time and rehearse switching traffic. Logical dumps alone do not provide point-in-time recovery.

## Tests

`TaskApiTest` uses the test profile and expects `TEST_DB_URL`, `TEST_DB_USERNAME` and `TEST_DB_PASSWORD`. Point them at a disposable database with migration permissions for the test run. Never use production. Run `python ci/run-tests.py` to use a disposable container, or `--database mysql` or `--database mariadb` for another database. See [Testing](testing.md). Exercise migrations from an empty database, upgrades from a prior schema, constraints and concurrent writes. Test runtime grants separately using the app role.
