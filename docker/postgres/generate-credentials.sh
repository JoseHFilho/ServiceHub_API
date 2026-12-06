#!/bin/sh
set -eu
umask 077

generate_once() {
    file=$1
    if [ -s "$file" ]; then
        return
    fi

    temporary=$(mktemp "${file}.XXXXXX")
    secret=$(head -c 48 /dev/urandom | base64 -w 0)
    [ "${#secret}" -eq 64 ]
    printf '%s\n' "$secret" > "$temporary"
    chmod 0444 "$temporary"
    # An overlapping initializer can publish first. Keep its complete file.
    if ! ln "$temporary" "$file" 2>/dev/null; then
        [ -s "$file" ]
    fi
    rm -f "$temporary"
}

generate_once /run/servicehub/db-admin/password
generate_once /run/servicehub/app/db-migration-password
generate_once /run/servicehub/app/db-runtime-password
generate_once /run/servicehub/app/jwt-secret
