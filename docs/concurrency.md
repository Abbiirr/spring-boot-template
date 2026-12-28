# Task concurrency

Tasks expose a numeric `version` in JSON and a strong ETag containing the
quoted version. POST, GET and successful PUT return the ETag. To prevent
overwriting a change made since your last read, send the ETag in `If-Match` on
PUT. For example, a GET with ETag `"0"` can be followed by a PUT with
`If-Match: "0"` and a JSON body containing the new title.

A stale tag returns 412. A malformed header returns 400. Strong tag lists and
`*` are accepted. Weak tags do not match. The wildcard checks existence.
A missing task returns 404. Omitting the header retains the existing
unconditional PUT behavior. Concurrent writes detected by JPA return 409
without a precondition and 412 with one. Read the latest representation before
retrying a conflict.

The database is authoritative. Hibernate increments the version on changed
rows and the service flushes before constructing the response. An unchanged
title need not increment the version. Cache entries use the v2 namespace and
include the version. Cache invalidation occurs after the database commits.
A failed Redis eviction may leave GET stale until TTL expiry, but PUT always
checks the database version.

Liquibase changeset 005 adds a non-null BIGINT version with default zero for
existing rows. During deployment, stop writes from older application versions
before enabling conditional updates. Older writers do not increment the
version, so mixed-version writers cannot provide concurrency protection.
Apply the migration before starting the new application.
