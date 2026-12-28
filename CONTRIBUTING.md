# Contributing

Bug reports, questions and pull requests are welcome. For a larger change, open an issue first so that the approach can be agreed before you write the code. Report security problems as described in [SECURITY.md](SECURITY.md), not in a public issue.

## Set up

You need Java 21, Python 3 and a running Docker daemon. Helm is needed only for `--all`. The Gradle wrapper downloads Gradle.

```sh
python ci/run-tests.py                       # PostgreSQL
python ci/run-tests.py --database mysql
python ci/run-tests.py --database mariadb
python ci/run-tests.py --all                 # PostgreSQL, Helm chart and the smoke suite
```

Each command starts its own disposable containers and removes them afterwards. See [Testing](docs/testing.md).

## Before you open a pull request

- Run the first command for every change. Run the MySQL and MariaDB commands if you touch persistence, and `--all` if you touch an integration, the Dockerfile, `ci` or `deploy`. State in the pull request which of them you ran.
- Add or update a test for every change in behavior. Tests must not depend on their order or on the speed of the machine. Use `MutableClock` instead of waiting.
- Update the guide in `docs` that describes the behavior.
- Keep each pull request to one topic.

## Conventions

- Write types out. Do not use `var`.
- Use `@RequiredArgsConstructor` when a constructor only assigns fields.
- Do not write SQL or JPQL strings in main code. Use derived repository methods, the Criteria API, or a locked entity that applies the rule itself. This keeps the code portable. See [Database](docs/database.md).
- Never edit a changeset that has been released. Add a new one, and make sure that it runs and rolls back on every tested database.
- Keep methods short, and keep repositories and entities inside their feature package. See [Service design](docs/design.md).
- Keep optional integrations disabled by default. The service must start without them.
- Never commit credentials, tokens, internal host names or personal data. The values in `ci` are fixtures for containers that exist only during a test.

## License

Contributions are licensed under the [Apache License 2.0](LICENSE), as described in section 5 of the license.
