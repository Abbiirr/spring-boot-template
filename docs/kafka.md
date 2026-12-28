# Kafka task snapshots

Enable with `KAFKA_ENABLED=true` and set `KAFKA_BOOTSTRAP_SERVERS` or `SPRING_KAFKA_BOOTSTRAP_SERVERS` to the broker addresses. Startup requires an explicit address. Kafka is disabled by default. The application exposes `POST /api/v1/tasks/{id}/snapshot` only when enabled. Use the existing API authentication requirements.

Send a JSON body such as `{"eventId":"4d8960ec-7358-46a0-86df-746b1ab85922"}`. Generate a UUID for each logical publication and reuse it when retrying the same publication. The endpoint reads the task and waits for broker acknowledgement. A timeout can leave delivery uncertain. A successful response means the broker acknowledged the message, and the audit projection is eventually consistent.

The message key is the task ID. The JSON value contains eventId, taskId and title. The consumer writes to task_snapshot_audit in a database transaction. Repeated identical event IDs are safe. Conflicting reuse is rejected. Kafka offsets may be committed after a database commit, so redelivery is expected. This endpoint does not provide an atomic database and Kafka transaction. The [Outbox](outbox.md) stores events in the transaction of the task change instead.

## Provisioning and operations

Provision `task-snapshots` and `task-snapshots.DLT` before enabling the feature. Give the application producer access to both topics and consumer access to the source topic and group `task-snapshot-audit`. Select partition counts and replication according to the environment. Configure TLS and SASL through Spring Kafka properties where required. The database migration creates the audit table.

The listener retries transient failures twice with a one-second delay, then publishes to the dead-letter topic. Invalid events go directly to the dead-letter topic. A failed dead-letter send is surfaced to the listener. Monitor consumer lag, dead-letter volume and producer errors. Investigate dead-letter records before replaying them with their original event IDs.
