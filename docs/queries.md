# Task queries

`GET /api/v1/tasks` returns tasks ordered by ascending ID. The optional
`limit` defaults to 25 and must be between 1 and 100. The optional `after`
is a nonnegative exclusive ID cursor and defaults to 0. Pass the returned
`nextAfter` as `after` on the next request, keeping the same title filter.
A null `nextAfter` indicates the end of the results.

Example: `GET /api/v1/tasks?limit=25&after=42&title=report`

The response contains `items` (each with `id` and `title`) and
`nextAfter`. The optional title filter is a case-insensitive substring,
trimmed and limited to 120 characters. Blank filters are ignored. SQL
parameters are bound through JdbcClient, and SQL LIKE wildcard characters
are escaped so they match literally. Invalid bounds or numeric values
return HTTP 400.

The query selects only response columns and reads one extra row to determine whether another page exists without a count query. The primary key supports ID range ordering. Consider a PostgreSQL trigram index if substring filtering becomes expensive.

Pagination does not provide a snapshot across requests. Inserts with higher IDs may appear on later pages and title changes can alter filter membership.
