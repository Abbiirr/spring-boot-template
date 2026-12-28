# Task snapshot outbox

Set `OUTBOX_ENABLED=true` and `KAFKA_ENABLED=true`, and configure
`KAFKA_BOOTSTRAP_SERVERS`. Liquibase creates the outbox table even when
publication is disabled. Existing manual snapshot endpoints remain available.

## Delivery

Each task creation or update inserts a snapshot in the same database transaction.
A scheduled dispatcher locks one due row, skipping rows that another dispatcher
holds, and sets a claim token and a 60-second lease. That transaction commits
before sending, so no database lock is held while sending. It then sends to
`task-snapshots`, marks the row `SENT` after Kafka confirms, and continues with
the next due row. One poll sends up to 100 rows and ends early when a send fails.

Expired claims are recoverable, and a claim token prevents stale workers from
completing a reclaimed row. A crash after Kafka accepts a message can cause
redelivery. The consumer deduplicates by event ID and rejects conflicting
payloads.

Multiple dispatchers and retries can deliver snapshots out of order. The
existing consumer stores an audit row per event and does not maintain a
latest-task projection. Consumers that require ordered state should include
an aggregate version and enforce it when applying updates.

The polling delay and initial delay can be set with `outbox.poll-delay-ms`
and `outbox.initial-delay-ms`. Lease and retry times come from the application
clock, so keep replica clocks synchronized to well within the lease.

## Failures and recovery

| Failure | Result |
| --- | --- |
| Broker unavailable, timeout or any unknown error | The row stays `PENDING` and is retried. The delay doubles from 2 seconds to at most one minute. After recovery, a row is sent within about a minute. |
| 1440 failed attempts, at least about a day of retries | The row becomes `DEAD`. Change `OutboxEvent.MAX_ATTEMPTS` to retry for a longer or shorter time. |
| The event cannot be serialized, or Kafka rejects it as too large | The row becomes `DEAD` at once, and other rows are not affected. |

`DEAD` rows are kept and never sent automatically. List them with

```sql
SELECT event_id, task_id, attempts, created_at FROM task_snapshot_outbox WHERE status = 'DEAD';
```

Fix the cause, then replay them. The dispatcher sends them on its next poll
with their original event ID and payload, so a consumer that already has an
event ignores it. Add a condition such as `AND task_id = 42` to select rows.

```sql
UPDATE task_snapshot_outbox SET status = 'PENDING', attempts = 0 WHERE status = 'DEAD';
```

## Monitoring

Two Micrometer gauges count rows: `outbox.events.pending` and
`outbox.events.dead`. Alert when the first keeps growing and when the second is
above zero. During an outage nothing else reports the backlog, because events no
longer fail within a minute. The template exposes only the health endpoint over
HTTP, so add a Micrometer registry for your monitoring system to export them.
Every replica reports the same numbers, because they come from the database, so
use the maximum and not the sum.

## Limitations

- `SENT` rows are never removed. Schedule a cleanup that fits your retention
  rules, and grant `DELETE` on the table to the role that runs it.
- There is no endpoint or screen for `DEAD` rows. Use the statements above.
- Delivery is at least once and unordered, as described above.

## Tests

Run `.\gradlew.bat test --tests "*OutboxDatabaseTest"` against the configured
test database. Tests cover rollback, retry, stable IDs, competing dispatchers,
stale claims, a broker outage of three hours, a crash during the final attempt,
undeliverable events, replay and metrics using a sender stub. The
[smoke suite](smoke.md) stops and restarts a real Kafka broker.
