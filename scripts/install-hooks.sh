#!/usr/bin/env bash
set -euo pipefail

# Installs either the pre-commit framework hook (preferred) or a lightweight
# git pre-commit hook that blocks .env / *.priv.pem and runs gitleaks if installed.
if command -v pre-commit >/dev/null 2>&1; then
    pre-commit install
    echo "Installed pre-commit framework hook from .pre-commit-config.yaml"
    exit 0
fi

HOOK_PATH=".git/hooks/pre-commit"
cat > "${HOOK_PATH}" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

# Block accidental staging of secret env files or Ed25519 private keys
if git diff --cached --name-only | grep -qE '(^|/)\.env$|(^|/)keys/|\.priv\.pem$'; then
    echo "ERROR: Refusing to commit secret file (.env, keys/, or *.priv.pem)."
    exit 1
fi

if command -v gitleaks >/dev/null 2>&1; then
    gitleaks protect --staged --config=.gitleaks.toml --redact --verbose
else
    echo "WARN: gitleaks not installed locally; install gitleaks or pre-commit for full secret scanning."
fi
EOF
chmod +x "${HOOK_PATH}"
echo "Installed lightweight git pre-commit hook at ${HOOK_PATH}"
