# API authorization

JWT authentication is enabled by default. Configure `JWT_ISSUER`,
`JWT_JWKS_URI` and `JWT_AUDIENCE` for the trusted issuer. Tokens must have
a valid signature, issuer, audience and expiration.

By default, any authenticated caller can access protected endpoints. Set
`AUTH_SCOPES_ENABLED=true` to require `service.read` for GET and HEAD and
`service.write` for other protected requests. Configure the identity provider
to include these permissions in the JWT `scope` claim as space-separated
values, or in the `scp` claim as an array. Spring Security maps them to
`SCOPE_service.read` and `SCOPE_service.write`. A write scope does not grant
read access automatically.

Health probes and documentation paths remain public. Swagger is disabled by
default and can be enabled with `SWAGGER_ENABLED=true`. Missing or invalid
tokens return 401. Valid tokens lacking the required scope return 403.
`AUTH_SCOPES_ENABLED=true` requires `AUTH_ENABLED=true`; the application
fails at startup if scopes are enabled with authentication disabled.

Use `AUTH_ENABLED=false` only in isolated environments where unauthenticated
access is intended. `SAGA_ENABLED` controls the optional saga feature and is
disabled by default.
