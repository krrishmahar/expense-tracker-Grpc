#!/usr/bin/env bash
set -euo pipefail

DOCKER_READABLE=false
ARGS=()
for arg in "$@"; do
    if [ "${arg}" = "--docker-readable" ]; then
        DOCKER_READABLE=true
    else
        ARGS+=("${arg}")
    fi
done

KID="${ARGS[0]:-ed25519-v1}"
OUT_DIR="${ARGS[1]:-keys}"

mkdir -p "${OUT_DIR}/previous"
PRIV="${OUT_DIR}/${KID}.priv.pem"
PUB="${OUT_DIR}/${KID}.pub.pem"

if [ -f "${PRIV}" ] || [ -f "${PUB}" ]; then
    echo "Refusing to overwrite existing key files for '${KID}' in ${OUT_DIR}/"
    exit 1
fi

openssl genpkey -algorithm ED25519 -out "${PRIV}"
openssl pkey -in "${PRIV}" -pubout -out "${PUB}"

if [ "${DOCKER_READABLE}" = true ]; then
    # For ephemeral local/CI smoke tests where non-root appuser (uid 100, gid 101) bind-mounts the key.
    chmod 644 "${PRIV}"
else
    chmod 600 "${PRIV}"
fi
chmod 644 "${PUB}"

echo "Generated Ed25519 keypair:"
echo "  Private key: ${PRIV} (profile-service only — keep secret!)"
echo "  Public key:  ${PUB} (published via /.well-known/jwks.json)"
if [ "${DOCKER_READABLE}" != true ]; then
    echo ""
    echo "Note: profile-service runs as non-root appuser (uid 100, gid 101) in Docker."
    echo "If bind-mounting ${PRIV}, grant read access with:"
    echo "  sudo chown 100:101 ${PRIV}   # preferred for persistent local/prod keys"
    echo "  (or regenerate with --docker-readable for ephemeral dev testing only)"
fi
echo ""
echo "To rotate from an older key (e.g. ed25519-v1 -> ${KID}):"
echo "  1. mv ${OUT_DIR}/ed25519-v1.pub.pem ${OUT_DIR}/previous/"
echo "  2. Update JWT_ACTIVE_KEY_ID=${KID}, JWT_EDDSA_PRIVATE_KEY_FILE=/run/keys/${KID}.priv.pem, JWT_EDDSA_PUBLIC_KEY_FILE=/run/keys/${KID}.pub.pem"
echo "  3. Restart profile-service (hot-reloads keys on restart)"
echo "  4. After JWT_EXPIRATION_MS, remove old .pub.pem from ${OUT_DIR}/previous/ and restart profile-service"
