#!/bin/sh
set -eu
: "${TEST_DB_URL:?JDBC URL of a dedicated disposable database required}"
: "${TEST_DB_USERNAME:?Test user required}"
: "${TEST_DB_PASSWORD:?Test password required}"
sh gradlew --no-daemon clean build
python3 ci/verify-chart.py
