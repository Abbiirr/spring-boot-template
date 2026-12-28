# RabbitMQ task notifications

Enable with `RABBIT_ENABLED=true` and provide `RABBIT_HOST`, `RABBIT_USERNAME` and `RABBIT_PASSWORD`. The corresponding `SPRING_RABBITMQ_*` settings are supported. Startup requires an explicit host and credentials. With the flag off, the notification routes,
listener and broker configuration are absent. The receipt table is still managed
by Liquibase.

## Local setup

Run a RabbitMQ broker, for example with Docker:

```powershell
docker run --name template-rabbit --detach --publish 127.0.0.1:5672:5672 --publish 127.0.0.1:15672:15672 --env RABBITMQ_DEFAULT_USER=template --env RABBITMQ_DEFAULT_PASS=local-only-password rabbitmq:4-management
$env:RABBIT_ENABLED = "true"
$env:RABBIT_HOST = "localhost"
$env:RABBIT_PORT = "5672"
$env:RABBIT_USERNAME = "template"
$env:RABBIT_PASSWORD = "local-only-password"
```

The management console is at
http://localhost:15672. The credentials above are for local development only.
For deployed environments, provision a dedicated vhost and least-privilege
credentials, configure TLS and keep credentials in the deployment secret store.
Pin the broker image to an approved version or digest. Start the app with its
normal database and authentication settings.

## Exercise the flow

1. Create a task through `POST /api/v1/tasks` with `{"title":"Review invoice"}`.
2. Submit `POST /api/v1/task-notifications/tasks/{taskId}` with the returned ID.
   The response is 202 with an event ID after a broker confirmation.
3. Poll `GET /api/v1/task-notifications/{eventId}`. A 204 means the worker
   committed its receipt. A 404 means no receipt exists yet, including when
   processing failed. Supply a bearer token when authentication is enabled.

The producer publishes persistent JSON to the durable direct exchange
`tasks.events`, using routing key `task.notification`. The durable
`tasks.notifications` queue is bound to that key. The worker validates the
message and inserts a receipt in the database. The event ID is the primary key,
so redelivery of the same event cannot create a second receipt. The transaction
commits before the listener returns and the container acknowledges the message.
An identical event ID and task ID is accepted as a redelivery. Reusing an event
ID for a different task is rejected and sent to the DLQ. Concurrent inserts
resolve through the primary key. A rejected insert is followed by a new
transaction that compares the event with the committed row.

## Failure handling

The publisher requires correlated confirms and mandatory returns. A broker
nack, unroutable message, send error or confirmation timeout fails the HTTP
request with 503. A timeout can be ambiguous because the broker may have
accepted the message. Each HTTP submission creates a new event ID, so retrying
the HTTP request can create another receipt. For reliable business publication,
add a transactional outbox and a client idempotency key appropriate to the
application's requirements.

The listener rejects malformed messages and processing failures without
requeueing. RabbitMQ routes them through `tasks.notifications.dead` to
`tasks.notifications.dlq`. This includes transient database failures. Inspect
DLQ messages and broker metrics, repair the cause, then replay deliberately
with the original event ID. The database key protects against duplicate
receipts on replay. Monitor queue depth, unacked deliveries, DLQ growth,
publisher failures and database availability. Configure retention, capacity,
backups and alerting for production. No automatic retry or DLQ replay is
configured in this example.
