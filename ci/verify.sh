#!/bin/sh
set -eu
: "${TEST_DB_URL:?Dedicated disposable PostgreSQL JDBC URL required}"
: "${TEST_DB_USERNAME:?Test user required}"
: "${TEST_DB_PASSWORD:?Test password required}"
sh gradlew --no-daemon clean build
helm lint deploy/chart -f deploy/production.example.yaml
helm template tasks deploy/chart -f deploy/production.example.yaml >/dev/null
helm template tasks deploy/chart --set image=test,secretName=db,config.DB_URL=jdbc:postgresql://db/tasks \
  --set-string config.AUTH_ENABLED=false >/dev/null
if helm template tasks deploy/chart --set image=test,secretName=db,config.DB_URL=jdbc:postgresql://db/tasks >/dev/null 2>&1; then
  echo "Chart accepted missing JWT configuration" >&2
  exit 1
fi
