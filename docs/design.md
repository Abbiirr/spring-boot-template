# Service design

## Feature boundaries

Use one package per business capability. Keep the controller, request/response records, service, entity and repository together while the feature is small. The sample types are package-private. Expose a narrow public service interface or facade when another feature needs an operation, as `TaskLookup` does for the messaging and job examples. Keep repositories internal. For a large feature split into api, application, domain and persistence packages and update visibility deliberately.

- The controller validates input and translates HTTP status, headers and DTOs. POST /api/v1/tasks accepts a title of 1–120 characters with at least one non-whitespace character. It returns 201 with a Location header. GET that URL returns the saved representation.
- The service owns transactions. Map entities before leaving the transaction because open-in-view is off. Use read-only transactions for reads. Avoid remote calls inside a write transaction.
- Persistence goes through JPA so that the service runs on several databases. Follow the conventions in [Database](database.md).
- The database enforces storage constraints. Add an ordered migration and update the entity together. Keep shared configuration and exception handling in common. Keep business rules inside their owning feature.
- The example accepts any authenticated caller with the configured audience. It has no tenant isolation or per-operation roles. For restricted operations add scope checks before the authenticated fallback in SecurityConfiguration, for example `requestMatchers(HttpMethod.POST, "/api/v1/tasks").hasAuthority("SCOPE_tasks.write")`. Issue the corresponding scope in Keycloak and test missing, insufficient and sufficient grants. Enforce ownership in the service and database query.

## Errors and documentation

GlobalExceptionHandler extends Spring MVC's ResponseEntityExceptionHandler. Validation returns 400 with fieldErrors. Malformed JSON and unsupported methods retain Spring's HTTP status. The example uses ResponseStatusException for a missing task. For reusable domain errors add typed exceptions and explicit handlers returning ProblemDetail, for example 409 for a business conflict. Unexpected exceptions are logged with a generic 500 response. Keep credentials, raw tokens, rejected values and database details out of responses and logs.

Security failures occur before MVC. ApiErrors writes problem JSON for 401 and 403. A missing or invalid token receives a Bearer challenge. A validation failure includes fields such as

```json
{"title":"Bad Request","status":400,"detail":"Request validation failed","fieldErrors":[{"field":"title","message":"must not be blank"}]}
```

With SWAGGER_ENABLED=true the UI at /swagger-ui/index.html and schema at /v3/api-docs are public to anyone who can reach the service. Restrict access at the gateway. With authentication enabled, select Authorize and paste the access token without the Bearer prefix. The API still checks every protected request.

## Verification

TaskApiTest exercises persistence, validation, malformed JSON, missing records and disabled documentation with authentication off. SecurityTest starts an ephemeral HTTP signing-key endpoint, signs test JWTs, and checks token rejection, successful authentication, probes and Swagger. Both use a real disposable database. Add tests for new migration constraints and business failures. Before promotion, exercise the deployed service with tokens from the target realm.

## Additional examples

The task API also supports PUT to rename an existing task. The list endpoint uses a keyset query with bound parameters and a bounded page size. See [Queries](queries.md). Optional cache, messaging, scheduling and directory examples have separate operational guides linked from the [README](../README.md).
