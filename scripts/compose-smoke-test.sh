#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
CREATED_TEMP_ENV=false

cleanup() {
    local exit_code=$?
    if [ "$exit_code" -ne 0 ]; then
        echo "Smoke test failed; dumping recent Compose logs..."
        docker compose logs --tail=100 || true
    fi
    docker compose down -v --remove-orphans || true
    if [ "$CREATED_TEMP_ENV" = true ] && [ -f .env ]; then
        rm -f .env
    fi
    exit "$exit_code"
}
trap cleanup EXIT

if [ ! -f .env ]; then
    CREATED_TEMP_ENV=true
    cat > .env <<'EOF'
SPRING_PROFILES_ACTIVE=prod
POSTGRES_USER=postgres
POSTGRES_PASSWORD=ci_postgres_password
POSTGRES_PORT=5432
PROFILE_DB_NAME=expense_tracker_profile_service
PROFILE_DB_USER=profile_svc_user
PROFILE_DB_PASSWORD=ci_profile_db_password
EXPENSE_DB_NAME=expense_tracker_expense_service
EXPENSE_DB_USER=expense_svc_user
EXPENSE_DB_PASSWORD=ci_expense_db_password
JWT_SECRET=ci-smoke-test-jwt-secret-key-at-least-32-bytes-long-0123456789
JWT_EXPIRATION_MS=86400000
EUREKA_PORT=8761
GATEWAY_PORT=8080
PROFILE_HTTP_PORT=8081
PROFILE_GRPC_PORT=9091
EXPENSE_HTTP_PORT=8082
EXPENSE_GRPC_PORT=9092
REDIS_PORT=6379
EOF
fi

echo "Building and starting Docker Compose stack..."
docker compose up -d --build

echo "Waiting for api-gateway readiness probe..."
for i in $(seq 1 60); do
    if curl -fsS "${GATEWAY_URL}/actuator/health/readiness" | grep -q '"status":"UP"'; then
        echo "api-gateway is ready!"
        break
    fi
    if [ "$i" -eq 60 ]; then
        echo "Timed out waiting for api-gateway readiness"
        exit 1
    fi
    sleep 3
done

EMAIL="smoke-$(date +%s)@example.com"
PASSWORD="StrongPassword123!"

echo "1. Registering user ${EMAIL}..."
REG_RESP=$(curl -fsS -X POST "${GATEWAY_URL}/api/v1/auth/register" \
    -H "Content-Type: application/json" \
    -d "{\"fullName\":\"Smoke User\",\"email\":\"${EMAIL}\",\"password\":\"${PASSWORD}\"}")

TOKEN=$(python3 -c 'import json,sys; print(json.load(sys.stdin)["token"]["token"])' <<< "${REG_RESP}")
if [ -z "${TOKEN}" ]; then
    echo "Failed to extract JWT from registration response: ${REG_RESP}"
    exit 1
fi

echo "2. Verifying /api/v1/profiles/me..."
curl -fsS "${GATEWAY_URL}/api/v1/profiles/me" \
    -H "Authorization: Bearer ${TOKEN}" | grep -q "${EMAIL}"

echo "3. Creating EXPENSE category..."
CAT_RESP=$(curl -fsS -X POST "${GATEWAY_URL}/api/v1/categories" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d '{"name":"Groceries","type":"EXPENSE"}')
CAT_ID=$(python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])' <<< "${CAT_RESP}")

echo "4. Setting base income (1000.00)..."
curl -fsS -X PUT "${GATEWAY_URL}/api/v1/income" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d '{"amount":1000.00}' | grep -q '1000'

echo "5. Creating expense transaction (250.50)..."
curl -fsS -X POST "${GATEWAY_URL}/api/v1/transactions" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d "{\"amount\":250.50,\"categoryId\":\"${CAT_ID}\",\"type\":\"EXPENSE\",\"description\":\"Weekly groceries\"}" \
    | grep -q '250.5'

echo "6. Verifying computed net balance (749.50)..."
BAL_RESP=$(curl -fsS "${GATEWAY_URL}/api/v1/balance" \
    -H "Authorization: Bearer ${TOKEN}")
python3 -c 'import json,sys; from decimal import Decimal; b=json.load(sys.stdin); assert Decimal(str(b["netBalance"])) == Decimal("749.50"), b' <<< "${BAL_RESP}"

echo "7. Verifying distributed Redis rate limiting (429 on /api/v1/auth/login burst)..."
GOT_429=false
for i in $(seq 1 15); do
    STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X POST "${GATEWAY_URL}/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\":\"${EMAIL}\",\"password\":\"${PASSWORD}\"}")
    if [ "${STATUS}" = "429" ]; then
        GOT_429=true
        break
    fi
done
if [ "${GOT_429}" != "true" ]; then
    echo "Expected HTTP 429 from auth rate limiter burst, but did not observe one"
    exit 1
fi

echo "Compose end-to-end smoke test PASSED!"
