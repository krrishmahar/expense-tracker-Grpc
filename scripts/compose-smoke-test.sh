#!/usr/bin/env bash
set -euo pipefail

PROJECT_NAME="${COMPOSE_PROJECT_NAME:-expense-tracker-smoke}"
POSTGRES_PORT="${POSTGRES_PORT:-5432}"
REDIS_PORT="${REDIS_PORT:-6379}"
EUREKA_PORT="${EUREKA_PORT:-8761}"
GATEWAY_PORT="${GATEWAY_PORT:-8080}"
PROFILE_HTTP_PORT="${PROFILE_HTTP_PORT:-8081}"
PROFILE_GRPC_PORT="${PROFILE_GRPC_PORT:-9091}"
EXPENSE_HTTP_PORT="${EXPENSE_HTTP_PORT:-8082}"
EXPENSE_GRPC_PORT="${EXPENSE_GRPC_PORT:-9092}"

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT}}"
EUREKA_URL="${EUREKA_URL:-http://localhost:${EUREKA_PORT}}"
PROFILE_URL="${PROFILE_URL:-http://localhost:${PROFILE_HTTP_PORT}}"
EXPENSE_URL="${EXPENSE_URL:-http://localhost:${EXPENSE_HTTP_PORT}}"

TEMP_ENV=".smoke.env"
KEYS_DIR=".smoke-keys"
COMPOSE=(docker compose -p "${PROJECT_NAME}" --env-file "${TEMP_ENV}")

cleanup() {
    local exit_code=$?
    if [ "$exit_code" -ne 0 ]; then
        echo "Smoke test failed; dumping recent Compose logs..."
        "${COMPOSE[@]}" logs --tail=100 || true
    fi
    "${COMPOSE[@]}" down -v --remove-orphans || true
    rm -f "${TEMP_ENV}"
    rm -rf "${KEYS_DIR}"
    exit "$exit_code"
}
trap cleanup EXIT

rm -rf "${KEYS_DIR}"
chmod +x scripts/generate-eddsa-keys.sh
./scripts/generate-eddsa-keys.sh --docker-readable ed25519-v1 "${KEYS_DIR}"

cat > "${TEMP_ENV}" <<EOF
SPRING_PROFILES_ACTIVE=prod
POSTGRES_USER=postgres
POSTGRES_PASSWORD=ci_postgres_password
POSTGRES_PORT=${POSTGRES_PORT}
PROFILE_DB_NAME=expense_tracker_profile_service
PROFILE_DB_USER=profile_svc_user
PROFILE_DB_PASSWORD=ci_profile_db_password
EXPENSE_DB_NAME=expense_tracker_expense_service
EXPENSE_DB_USER=expense_svc_user
EXPENSE_DB_PASSWORD=ci_expense_db_password
JWT_ALGORITHM=EdDSA
JWT_ACTIVE_KEY_ID=ed25519-v1
JWT_KEYS_HOST_DIR=./${KEYS_DIR}
JWT_EDDSA_PRIVATE_KEY_FILE=/run/keys/ed25519-v1.priv.pem
JWT_EDDSA_PUBLIC_KEY_FILE=/run/keys/ed25519-v1.pub.pem
JWT_EDDSA_PREVIOUS_PUBLIC_KEYS_DIR=/run/keys/previous
JWT_JWKS_URI=http://profile-service:8081/.well-known/jwks.json
JWT_JWKS_CACHE_TTL=5m
JWT_JWKS_MIN_REFETCH_INTERVAL=30s
JWT_JWKS_CACHE_MAX_AGE_SECONDS=300
JWT_EXPIRATION_MS=86400000
EUREKA_PORT=${EUREKA_PORT}
GATEWAY_PORT=${GATEWAY_PORT}
PROFILE_HTTP_PORT=${PROFILE_HTTP_PORT}
PROFILE_GRPC_PORT=${PROFILE_GRPC_PORT}
EXPENSE_HTTP_PORT=${EXPENSE_HTTP_PORT}
EXPENSE_GRPC_PORT=${EXPENSE_GRPC_PORT}
REDIS_PORT=${REDIS_PORT}
EOF

echo "Building and starting isolated Docker Compose smoke stack (${PROJECT_NAME})..."
"${COMPOSE[@]}" up -d --build

wait_ready() {
    local name="$1"
    local url="$2"
    echo "Waiting for ${name} readiness probe (${url})..."
    for i in $(seq 1 60); do
        if curl -fsS "${url}" | grep -q '"status":"UP"'; then
            echo "${name} is UP!"
            return 0
        fi
        if [ "$i" -eq 60 ]; then
            echo "Timed out waiting for ${name} readiness"
            return 1
        fi
        sleep 3
    done
}

echo "=== Smoke Check 1: Application startup & health endpoints ==="
wait_ready "eureka-service" "${EUREKA_URL}/actuator/health/readiness"
wait_ready "profile-service" "${PROFILE_URL}/actuator/health/readiness"
wait_ready "expense-service" "${EXPENSE_URL}/actuator/health/readiness"
wait_ready "api-gateway" "${GATEWAY_URL}/actuator/health/readiness"

echo "=== Smoke Check 2: Database connectivity & Flyway migrations ==="
"${COMPOSE[@]}" exec -T postgres psql -U postgres -d expense_tracker_profile_service -c "SELECT version, success FROM flyway_schema_history WHERE success = true;" | grep -q "1"
"${COMPOSE[@]}" exec -T postgres psql -U postgres -d expense_tracker_expense_service -c "SELECT version, success FROM flyway_schema_history WHERE success = true;" | grep -q "1"

echo "=== Smoke Check 3: Public JWKS endpoint (Ed25519, no private key material) ==="
JWKS_RESP=$(curl -fsS "${PROFILE_URL}/.well-known/jwks.json")
python3 -c 'import json,sys; j=json.load(sys.stdin); ks=j["keys"]; assert len(ks)>=1, j; assert ks[0]["kty"]=="OKP" and ks[0]["crv"]=="Ed25519" and ks[0]["alg"]=="EdDSA" and "d" not in ks[0], ks[0]' <<< "${JWKS_RESP}"

echo "=== Smoke Check 4: Critical endpoints & auth guard ==="
UNAUTH_STATUS=$(curl -s -o /dev/null -w '%{http_code}' "${GATEWAY_URL}/api/v1/balance")
if [ "${UNAUTH_STATUS}" != "401" ]; then
    echo "Expected 401 on unauthenticated /api/v1/balance, got ${UNAUTH_STATUS}"
    exit 1
fi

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

python3 -c 'import base64,json,sys; h=sys.argv[1].split(".")[0]; h+="="*(-len(h)%4); d=json.loads(base64.urlsafe_b64decode(h)); assert d["alg"]=="EdDSA" and d["kid"]=="ed25519-v1", d' "${TOKEN}"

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

echo "7. Verifying distributed Redis rate limiting (429 on concurrent /api/v1/auth/login burst > 20)..."
STATUS_FILE=$(mktemp)
for i in $(seq 1 35); do
    curl -s -o /dev/null -w '%{http_code}\n' -X POST "${GATEWAY_URL}/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\":\"${EMAIL}\",\"password\":\"${PASSWORD}\"}" >> "${STATUS_FILE}" &
done
wait
GOT_429=false
if grep -q '^429$' "${STATUS_FILE}"; then
    GOT_429=true
fi
rm -f "${STATUS_FILE}"
if [ "${GOT_429}" != "true" ]; then
    echo "Expected HTTP 429 from auth rate limiter burst, but did not observe one"
    exit 1
fi

echo "Compose end-to-end smoke test PASSED!"
