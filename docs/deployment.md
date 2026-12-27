# Build, deployment and recovery

This service is a stateless Java 21 container. PostgreSQL and the OpenID
Connect issuer are external dependencies. Keep production values and secrets
in the environment/cluster configuration, not in this repository.

## 1. CI verification

Run `ci/verify.sh` in CI with a dedicated, disposable PostgreSQL database. The
three variables below are required (and are consumed by
`src/test/resources/application-test.yml`):

```sh
export TEST_DB_URL='jdbc:postgresql://postgres-ci:5432/tasks_test'
export TEST_DB_USERNAME='tasks_test'
export TEST_DB_PASSWORD='use-the-ci-secret-store'
sh ci/verify.sh
```

The script runs `sh gradlew --no-daemon clean build`, then lints and renders
the Helm chart. It also verifies that JWT settings are required when
`AUTH_ENABLED` is true. Do not print these variables in CI logs. The test
database must not be a production database.

## 2. Build, publish and promote the image

The Docker build expects the CI-built artifact at `build/libs/app.jar` and
copies it into the minimal runtime image. Build only after the verification
step succeeds, and publish an immutable commit or release tag:

```sh
docker build --pull -t registry.example.com/platform/tasks:${GIT_SHA} .
docker push registry.example.com/platform/tasks:${GIT_SHA}
```

Promote the exact tested image digest (prefer a digest over a mutable tag) to
the production deployment. Record the digest and CI run together; do not
rebuild the image during promotion.

## 3. Docker Compose host

For a single container host, create a protected runtime file outside the
repository, for example `/etc/tasks/api.env`, containing the runtime names
`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_POOL_SIZE` (optional),
`AUTH_ENABLED`, `JWT_ISSUER`, `JWT_JWKS_URI`, `JWT_AUDIENCE`, and
`SWAGGER_ENABLED` (normally `false`). Restrict it to the service operator and
never commit or paste it into logs. `DB_URL` must use the production TLS
settings appropriate for the database.

Set the image and env-file path for `compose.yaml`, then deploy:

```sh
export API_IMAGE='registry.example.com/platform/tasks@sha256:<tested-digest>'
export API_ENV_FILE='/etc/tasks/api.env'
docker compose -f compose.yaml pull api
docker compose -f compose.yaml up -d api
docker compose -f compose.yaml ps
docker compose -f compose.yaml logs --tail=100 api
```

The compose service binds `127.0.0.1:8080` only, runs read-only with all
capabilities dropped, and has a 40-second stop grace period. Put a deliberately
configured TLS reverse proxy in front of it if it must be externally reachable.

## 4. Kubernetes secret and configuration

`deploy/production.example.yaml` is a template for non-secret values. Copy it
to the environment configuration repository and change the image, database
URL, and JWT issuer/JWKS/audience. With authentication enabled (the default),
all three JWT values are required. The chart places `DB_URL` and non-secret
settings in a ConfigMap; `DB_USERNAME` and `DB_PASSWORD` must be in the
Kubernetes Secret named by `secretName`.

Prepare a protected file containing only the secret keys, such as
`/secure/tasks-db.env`:

```text
DB_USERNAME=tasks_app
DB_PASSWORD=<password>
```

Provision it without putting values on the command line or displaying the
generated YAML:

```sh
kubectl -n production create secret generic tasks-db \
  --from-env-file=/secure/tasks-db.env \
  --dry-run=client -o yaml | kubectl apply -f -
```

Do not use `kubectl get secret ... -o yaml` in logs, enable shell tracing, or
commit the env file. Use the cluster's secret-management integration instead
when one is available. A secret rotation requires updating the Secret and
restarting the workload so the environment is re-read.

## 5. Helm release

The example values use release name `tasks`, Secret `tasks-db`, and a
PostgreSQL URL with certificate verification. Install or upgrade with the
tested image (and an image-pull secret in the values file when the registry is
private):

```sh
helm upgrade --install tasks deploy/chart \
  --namespace production --create-namespace \
  --values deploy/production.example.yaml \
  --set image='registry.example.com/platform/tasks@sha256:<tested-digest>' \
  --set secretName=tasks-db \
  --wait --timeout 5m --atomic
```

The Deployment runs two replicas by default, as a non-root UID `10001`, with a
read-only root filesystem and a 40-second termination grace period. Its
startup probe is `GET /actuator/health/liveness` (5 seconds, up to 36
failures); readiness is `GET /actuator/health/readiness` every 5 seconds and
includes the database; liveness is the liveness endpoint every 10 seconds.
The Service is a `ClusterIP` on port 80 targeting container port 8080.

## 6. Post-deploy checks

```sh
helm status tasks -n production
kubectl -n production rollout status deployment/tasks --timeout=5m
kubectl -n production get pods,svc
kubectl -n production logs deployment/tasks --tail=100
```

From an operator workstation, check the service without exposing it publicly:

```sh
kubectl -n production port-forward svc/tasks 18080:80
curl -fsS http://127.0.0.1:18080/actuator/health/liveness
curl -fsS http://127.0.0.1:18080/actuator/health/readiness
```

The readiness check should only be considered successful when the database is
reachable. Confirm the application through the normal authenticated API path;
Swagger and API docs remain disabled unless `SWAGGER_ENABLED=true` is
explicitly configured.

## 7. Rollback and migrations

Liquibase runs migrations during application startup. Take and verify a
database backup before a production release, and use expand/contract changes
for rolling deployments: add compatible schema first, deploy code, then remove
old schema only after all old pods are gone. A Helm/image rollback does **not**
automatically undo a Liquibase migration, and rolling back the application can
fail if the newer schema is incompatible. Treat the rollback SQL in a
changelog as a reviewed, migration-specific operation; do not run it
automatically during an incident.

To roll back the workload to a previously known-good image or Helm revision:

```sh
helm history tasks -n production
helm rollback tasks <REVISION> -n production --wait --timeout 5m
kubectl -n production rollout status deployment/tasks --timeout=5m
```

Before changing the database after a failed release, stop and assess running
pods, Liquibase state, backups, and compatibility with the intended image.

## 8. Troubleshooting

- **`ImagePullBackOff`**: verify the exact image digest exists and that the
  configured `imagePullSecrets` can read the registry.
- **`CrashLoopBackOff`**: inspect `kubectl -n production logs deployment/tasks
  --previous` and `describe pod`; check `DB_URL`, secret keys, JWT settings,
  database TLS/connectivity, and Liquibase errors.
- **Readiness failures**: the readiness probe includes the database. Check
  PostgreSQL network policy, credentials, certificate validation, and whether
  Liquibase completed. Liveness alone does not prove database readiness.
- **Pods pending or repeatedly evicted**: inspect `kubectl -n production
  describe pod` and cluster events; the chart requests 250m CPU/512Mi and
  limits 1 CPU/1Gi per pod.
- **Upgrade stuck**: inspect `helm status`, rollout events, and both current
  and previous pod logs before using `helm rollback`. Do not delete pods or
  alter the database as a first response.
