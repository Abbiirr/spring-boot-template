# Task snapshots

The optional scheduler records one UTC-day snapshot of the number of tasks among the newest 1,000 IDs. The count is capped at 1,000 and is not a total task count. The first successful poll of a UTC day captures the sample at that time. Days without a successful poll are not backfilled.

## Configuration

Scheduling is disabled by default. Enable it with `JOBS_ENABLED=true` on the replicas that should poll. Each replica uses the same database and schema. The following Spring properties can be supplied through application configuration or command-line arguments.

| Property | Default | Purpose |
| --- | --- | --- |
| `app.jobs.enabled` | `false` | Enable scheduling and the snapshot poller. |
| `app.jobs.task-snapshot.delay-ms` | `60000` | Delay after a poll finishes. |
| `app.jobs.task-snapshot.initial-delay-ms` | `10000` | Delay before the first poll. |

Use positive delays. Liquibase creates the snapshot table even when scheduling is disabled. Deploy migrations before enabling the job. The database role needs to read tasks and to read and insert snapshots.

## Coordination and recovery

Each poll first checks for the snapshot of the current UTC day and stops if it exists. Otherwise it counts tasks and inserts the row. The snapshot day is the primary key, so when replicas compete, one insert succeeds and the others are treated as already done. No lock is held between polls. The UTC day comes from the clock of the replica, so keep replica clocks synchronized.

The query selects at most 1,000 task IDs in descending primary-key order. A ten-second transaction timeout limits database work. Exceptions roll back the transaction and are reported by Spring's scheduler; the next poll retries. No external side effects occur inside the job. Inspect `task_daily_snapshots` and application logs to verify progress. Disable the property and restart replicas to stop polling. The table retains existing snapshots.
