#!/bin/sh
set -eu

if [ -z "${POSTGRES_PASSWORD:-}" ]; then
    export POSTGRES_PASSWORD_FILE=/run/servicehub/db-admin/password
fi
if [ -z "${DB_MIGRATION_PASSWORD:-}" ]; then
    DB_MIGRATION_PASSWORD=$(cat /run/servicehub/app/db-migration-password)
    export DB_MIGRATION_PASSWORD
fi
if [ -z "${DB_RUNTIME_PASSWORD:-}" ]; then
    DB_RUNTIME_PASSWORD=$(cat /run/servicehub/app/db-runtime-password)
    export DB_RUNTIME_PASSWORD
fi

exec docker-entrypoint.sh "$@"
