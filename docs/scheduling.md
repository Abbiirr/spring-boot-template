# Task snapshots

The optional scheduler records one UTC-day snapshot of the number of tasks among the newest 1,000 IDs. The count is capped at 1,000 and is not a total task count. The first successful poll of a UTC day captures the sample at that time. Days without a successful poll are not backfilled.

## Configuration

Scheduling is disabled by default. Enable it with `JOBS_ENABLED=true` on the replicas that should poll. Each replica uses the same PostgreSQL database and schema. The following Spring properties can be supplied through application configuration or command-line arguments.

| Property | Default | Purpose |
| --- | --- | --- |
| `app.jobs.enabled` | `false` | Enable scheduling and the snapshot poller. |
| `app.jobs.task-snapshot.delay-ms` | `60000` | Delay after a poll finishes. |
| `app.jobs.task-snapshot.initial-delay-ms` | `10000` | Delay before the first poll. |

Use positive delays. The `starter:002` Liquibase change creates the snapshot table even when scheduling is disabled. Deploy migrations before enabling the job. The database role needs access to the tasks and snapshot tables and permission to execute PostgreSQL advisory-lock functions.

## Coordination and recovery

A transaction takes a nonblocking PostgreSQL advisory lock using the reserved two-integer key `(714205, 1)`. The lock is released automatically on commit or rollback. A competing replica skips that poll. The snapshot day primary key and `ON CONFLICT DO NOTHING` also make repeated polls idempotent. PostgreSQL supplies the UTC date and timestamp, so replica clock differences do not determine the day.

The query selects at most 1,000 task IDs in descending primary-key order. A ten-second transaction timeout limits database work. Exceptions roll back the transaction and are reported by Spring's scheduler; the next poll retries. No external side effects occur inside the job. Inspect `task_daily_snapshots` and application logs to verify progress. Disable the property and restart replicas to stop polling. The table retains existing snapshots.
