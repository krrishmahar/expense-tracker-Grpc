#!/usr/bin/env bash
set -euo pipefail

SUITE="${1:-load}"
BASE_URL="${BASE_URL:-http://localhost:8080}"

if ! command -v k6 >/dev/null 2>&1; then
    echo "k6 is not installed. Install k6 (https://grafana.com/docs/k6/latest/set-up/install-k6/)"
    echo "or run the JVM perf suite instead: ./mvnw -B -pl api-gateway -Dtest=ResilienceAndRateLimitPerfTest test"
    exit 1
fi

SCRIPT="perf/k6/${SUITE}.js"
if [ ! -f "${SCRIPT}" ]; then
    echo "Unknown suite '${SUITE}'. Choose one of: load, stress, spike, endurance, scalability"
    exit 1
fi

exec k6 run -e "BASE_URL=${BASE_URL}" "${SCRIPT}"
