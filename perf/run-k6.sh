#!/usr/bin/env bash
set -euo pipefail

SUITE="${1:-baseline}"
shift || true

if ! command -v k6 >/dev/null 2>&1; then
    echo "k6 is not installed. Install k6 (https://grafana.com/docs/k6/latest/set-up/install-k6/)"
    echo "or run the JVM perf suite: ./mvnw -B -pl api-gateway -Dtest=ResilienceAndRateLimitPerfTest test"
    exit 1
fi

SCRIPT="perf/k6/${SUITE}.js"
if [ ! -f "${SCRIPT}" ]; then
    echo "Unknown suite '${SUITE}'. Choose one of: baseline, load, rate-limit, stress, spike, endurance, scalability, grpc-load, e2e"
    exit 1
fi

exec k6 run --summary-trend-stats="avg,min,med,max,p(90),p(95),p(99)" "${SCRIPT}" "$@"
