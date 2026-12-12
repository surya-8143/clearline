#!/usr/bin/env bash
set -euo pipefail
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock \
  -v clearline-trivy-cache:/root/.cache/trivy aquasec/trivy:0.77.0 \
  image --scanners vuln --severity HIGH,CRITICAL --exit-code 1 "$1"
