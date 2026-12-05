#!/bin/sh
set -eu

if [ -n "${SERVICEHUB_DEMO_SECRETS_DIR:-}" ]; then
    DB_PASSWORD=${DB_PASSWORD:-$(cat "$SERVICEHUB_DEMO_SECRETS_DIR/db-runtime-password")}
    SPRING_FLYWAY_PASSWORD=${SPRING_FLYWAY_PASSWORD:-$(cat "$SERVICEHUB_DEMO_SECRETS_DIR/db-migration-password")}
    JWT_SECRET=${JWT_SECRET:-$(cat "$SERVICEHUB_DEMO_SECRETS_DIR/jwt-secret")}
    export DB_PASSWORD SPRING_FLYWAY_PASSWORD JWT_SECRET
fi

exec java -Duser.timezone="${TZ:-America/Sao_Paulo}" -XX:MaxRAMPercentage=65.0 -jar /opt/servicehub/app.jar "$@"
