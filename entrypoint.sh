#!/usr/bin/env bash
set -euo pipefail

create_db_and_owner() {
    local db_name="$1"
    local db_user="$2"
    local db_pass="$3"

    echo "Provisioning database '$db_name' owned by '$db_user'"
    psql -v ON_ERROR_STOP=1 \
        --username "$POSTGRES_USER" \
        --dbname "postgres" \
        --set=db_name="$db_name" \
        --set=db_user="$db_user" \
        --set=db_pass="$db_pass" <<-'EOSQL'
        SELECT format('CREATE USER %I WITH PASSWORD %L', :'db_user', :'db_pass')
        WHERE NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = :'db_user')
        \gexec

        SELECT format('CREATE DATABASE %I OWNER %I', :'db_name', :'db_user')
        WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'db_name')
        \gexec
EOSQL

    psql -v ON_ERROR_STOP=1 \
        --username "$POSTGRES_USER" \
        --dbname "$db_name" \
        --set=db_user="$db_user" <<-'EOSQL'
        SELECT format('ALTER SCHEMA public OWNER TO %I', :'db_user')
        \gexec
        SELECT format('GRANT ALL PRIVILEGES ON SCHEMA public TO %I', :'db_user')
        \gexec
EOSQL
}

if [ -n "${PROFILE_DB_NAME:-}" ] && [ -n "${PROFILE_DB_USER:-}" ] && [ -n "${PROFILE_DB_PASSWORD:-}" ]; then
    create_db_and_owner "$PROFILE_DB_NAME" "$PROFILE_DB_USER" "$PROFILE_DB_PASSWORD"
fi

if [ -n "${EXPENSE_DB_NAME:-}" ] && [ -n "${EXPENSE_DB_USER:-}" ] && [ -n "${EXPENSE_DB_PASSWORD:-}" ]; then
    create_db_and_owner "$EXPENSE_DB_NAME" "$EXPENSE_DB_USER" "$EXPENSE_DB_PASSWORD"
fi

if [ -z "${PROFILE_DB_NAME:-}" ] && [ -n "${POSTGRES_MULTIPLE_DATABASES:-}" ]; then
    for db in $(echo "$POSTGRES_MULTIPLE_DATABASES" | tr ',' ' ' | xargs); do
        create_db_and_owner "$db" "$db" "${POSTGRES_PASSWORD:-postgres}"
    done
fi
