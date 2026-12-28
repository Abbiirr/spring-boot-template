# Security policy

## Report a vulnerability

Do not open a public issue. Use **Report a vulnerability** on the **Security** tab of the GitHub repository, which sends a private report to the maintainers.

Include the affected commit, the configuration, the steps to reproduce and the impact. Remove real credentials and personal data from the report. This project is maintained on a best-effort basis and offers no guaranteed response time.

## Supported versions

Only the latest commit on the `main` branch receives fixes. A project created from this template is an independent copy and does not receive updates, so watch this repository and apply fixes yourself.

## Scope

In scope are the code, the defaults, the container image definition, the Helm chart and the guides in this repository. Report problems in Spring Boot or another dependency to its own project. You are welcome to report here that the template should move to a fixed version.

## Before you deploy

This is a starting point, not a hardened product. Review at least the following:

- Keep `AUTH_ENABLED=true`. With `false`, every request is allowed.
- The sample API accepts any valid token for the configured audience. It has no tenants and no ownership checks. Set `AUTH_SCOPES_ENABLED=true` for read and write scopes, and add the rules that your domain needs. See [Authorization](docs/authorization.md).
- Swagger is public when `SWAGGER_ENABLED=true`. Restrict it at the gateway, or leave it disabled.
- Use TLS for the database, Redis, Kafka and RabbitMQ, and separate database roles for migration and runtime. See [Infrastructure](docs/infrastructure.md) and [Database](docs/database.md).
- Supply secrets through your platform. The credentials in `ci` are public test fixtures and must never be used anywhere else.
- Keep dependencies current. See [Dependencies](docs/dependencies.md).
