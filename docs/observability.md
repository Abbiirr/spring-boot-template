# Request correlation

Every HTTP request receives an `X-Request-ID` response header. A supplied ID is
accepted when it contains 1–64 ASCII letters, digits, dots, underscores or
hyphens. Missing and invalid IDs are replaced with a random UUID. The filter
runs before the security chain, so rejected requests also receive the header.
Clients can include the ID when reporting an incident.

The request ID is stored in SLF4J MDC under `requestId` for the duration of the
request. The filter restores any previous value in a finally block. The
console logging pattern includes this field. Avoid logging tokens, credentials,
request bodies or other sensitive data. IDs supplied by callers are untrusted
and must never be used for authorization.

This ID correlates logs for one HTTP request. It does not provide distributed
tracing or automatically propagate to asynchronous tasks, Kafka or RabbitMQ.
For distributed tracing, configure Micrometer Tracing and an appropriate
OpenTelemetry bridge/exporter, and verify context propagation through each
transport. Treat sampling and exporter endpoints as environment configuration.

The focused filter tests cover valid and invalid IDs, cleanup, downstream
rejection and exceptions. Add assertions to the application's security
integration tests when changing filter registration or security ordering.
