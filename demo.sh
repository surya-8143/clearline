#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p .local/m2
python3 scripts/compose-env.py
compose=(docker compose --env-file .local/compose/.env -f deploy/compose.yml)
cleanup() { "${compose[@]}" down; }
trap cleanup EXIT
mvn -B -ntp -Dmaven.repo.local="$PWD/.local/m2" verify
"${compose[@]}" up -d --build
for port in 18080 18081 18082 18083 18084; do
  curl --silent --show-error --fail --retry 60 --retry-all-errors --retry-delay 2 "http://127.0.0.1:$port/actuator/health"
done
python3 scripts/compose-smoke.py
python3 scripts/compose-chaos.py
python3 scripts/compose-audit.py
echo 'PASS: payment recovery, bank journals and Kafka event invariants.'
