# Task cache

Redis caching is optional. The default is disabled and task reads use the database directly.
Set `REDIS_ENABLED=true` and supply `REDIS_HOST` or `SPRING_DATA_REDIS_HOST`.
The Spring Boot Redis URL is also supported. Configure `REDIS_PORT` (default
6379), `SPRING_DATA_REDIS_USERNAME`, `REDIS_PASSWORD` or
`SPRING_DATA_REDIS_PASSWORD`, and, where needed,
`SPRING_DATA_REDIS_SSL_ENABLED=true`. Supply credentials through your secret
manager. Set `app.cache.tasks.ttl` in Spring configuration (or
`REDIS_TASK_TTL`) to change the default 5m TTL. The TTL must be at least 1ms.

## Behavior

GET reads through a versioned JSON cache keyed by task ID. A miss loads from
the database and fills the cache after the read transaction commits. Missing tasks
are never cached. POST creates a new database row. PUT updates the row and
invalidates the cached value after commit. A rolled-back update leaves the cache
untouched.

A per-key random generation fences cache fills against concurrent invalidation.
Redis Lua scripts atomically compare the generation before filling, or replace
the generation and delete the value on eviction. Both keys share a Redis Cluster
hash tag. Generation keys expire as well. A read started before an update cannot
refill the old value after successful invalidation.

Redis failures and malformed cached values fall back to the database. Failed
writes or evictions are logged without recording cached values or credentials.
While Redis is unreachable, a read waits for up to two 2-second timeouts before it
uses the database, and it holds a database connection meanwhile. Lower
`spring.data.redis.timeout` and `spring.data.redis.connect-timeout`, or disable the
cache, if that is too slow for your traffic.
A failed eviction can leave a stale value until its TTL expires. Monitor cache
warning rates and Redis availability. For strict read-after-write guarantees,
disable caching or use a durable invalidation mechanism. Changes made outside
this service also remain visible only after expiry or explicit invalidation.

## Provisioning

Provision a dedicated Redis instance or a dedicated key namespace with network
access limited to the application. Configure authentication and TLS for remote
connections, enforce an appropriate memory limit and eviction policy, and
monitor memory, latency, connection errors and evictions. The application needs
permission for GET, SET, DEL and Lua script execution. Redis is disposable
cache storage and the database remains the source of truth. Keep task data out of
shared Redis deployments unless access controls meet the data classification.
Test connectivity and the GET/PUT/GET sequence against the target environment
before enabling in production. Disable `REDIS_ENABLED` to bypass the cache.
