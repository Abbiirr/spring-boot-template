# Dependencies

## Resolution

`build.gradle` applies the Spring Boot 3.5.16 Gradle plugin and imports its dependency BOM using `implementation platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES)`. This supplies compatible versions for managed coordinates such as Spring starters, Liquibase and the JDBC drivers. The `database` property in `gradle.properties` selects the one driver that is packaged. See [Database](database.md). The BOM constrains library versions and does not install services. Springdoc is explicitly pinned because it is outside Boot's managed set. The project uses Java 21 and the Gradle wrapper.

Lombok is used only for `@RequiredArgsConstructor`, at the version that Boot manages. It is a compile-time dependency and is not packaged. Declare injected dependencies as `private final` fields. Write a constructor by hand when it validates or converts its arguments. An optional dependency is a `@Nullable` field.

Use `implementation` for application libraries, `runtimeOnly` for the JDBC driver, and `testImplementation` for test libraries. Add a dependency only when code or an enabled integration needs it. If adding a cloud stack here, check its compatibility with Boot and import the corresponding BOM deliberately.

Redis requires a Redis server and the Spring Data Redis starter when enabling the cache implementation. Kafka uses the managed `spring-kafka` library and RabbitMQ uses `spring-boot-starter-amqp`. Their enabled integrations need reachable brokers. Scheduling is provided by Spring scheduling and does not require a broker for local jobs. Review each optional module's source and configuration before enabling it. Decide how its failure affects the application and readiness. The task cache catches Redis failures and falls back to database reads, with bounded TTL and generation-based invalidation. A required message consumer needs explicit retry, dead-letter and idempotency policies. Scheduled jobs running on multiple replicas need coordination or idempotent work.

## Review and diagnosis

Review Boot release notes, supported Java versions and the compatibility of external libraries before changing versions. Upgrade the BOM and wrapper in a reviewable change, inspect resolved dependencies, and run tests against supported services. Check security advisories and remove unused dependencies. Avoid overriding managed versions without documenting the reason and testing the resulting graph.

```powershell
.\gradlew.bat dependencies --configuration runtimeClasspath
.\gradlew.bat dependencyInsight --configuration runtimeClasspath --dependency postgresql
.\gradlew.bat dependencyInsight --configuration testRuntimeClasspath --dependency junit
.\gradlew.bat test bootJar
```

Use `./gradlew` on Unix. Dependency insight shows selection reasons and paths for conflicting versions. Run the wrapper build in CI with Java 21, a disposable database and the test database environment variables described in [database.md](database.md). Test optional integrations in jobs that provision their services. Check the produced executable jar and verify health endpoints during deployment.

## Repositories and credentials

The template resolves libraries from Maven Central. For an approved private repository, configure its URL and read credentials through CI secrets or user-level Gradle properties. Keep credentials out of source control, build logs and artifacts. Restrict repository content to the intended group IDs and use HTTPS. Use Gradle dependency verification and review checksums when introducing new artifacts. Prefer fixed versions and avoid dynamic selectors in release builds.

## Runtime configuration

Provide `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` through the deployment secret mechanism. Configure JWT issuer, JWK location and audience for authenticated deployments as required by the security configuration. Keep local environment files private. Separate migration credentials from runtime credentials as described in [database.md](database.md). Dependency declarations do not supply database, Redis or broker endpoints.

The health readiness group currently includes the database. A database outage should remove the instance from traffic. Keep liveness independent of external services to avoid restart storms. Decide whether optional cache failures should affect readiness based on database capacity and fallback behavior. For required brokers, monitor connectivity, consumer lag and dead-letter volume, and configure readiness only after defining how traffic behaves during an outage.
