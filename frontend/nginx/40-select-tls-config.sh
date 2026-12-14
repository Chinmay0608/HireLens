#!/bin/sh
set -eu

SERVER_NAME_VALUE="${SERVER_NAME:-_}"
CERT_FILE="/etc/nginx/certs/fullchain.pem"
KEY_FILE="/etc/nginx/certs/privkey.pem"

is_valid_hostname() {
    echo "$1" | grep -Eq '^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*$'
}

if [ -f "$CERT_FILE" ] && [ -f "$KEY_FILE" ]; then
    CANONICAL_HOST=""
    for token in $SERVER_NAME_VALUE; do
        if [ "$token" = "_" ] || ! is_valid_hostname "$token"; then
            echo "ERROR: HireLens HTTPS deployment requires an explicit valid SERVER_NAME domain (e.g. hirelens.example.com); refusing to start with SERVER_NAME='${SERVER_NAME_VALUE}'." >&2
            exit 1
        fi
        if [ -z "$CANONICAL_HOST" ]; then
            CANONICAL_HOST="$token"
        fi
    done

    if [ -z "$CANONICAL_HOST" ]; then
        echo "ERROR: HireLens HTTPS deployment requires a non-empty SERVER_NAME." >&2
        exit 1
    fi

    echo "HireLens Nginx: TLS certificate detected for '${CANONICAL_HOST}' — enabling HTTPS + HSTS configuration."
    TEMPLATE="/etc/nginx/hirelens-templates/https.conf"
    sed \
        -e "s/__SERVER_NAME__/${SERVER_NAME_VALUE}/g" \
        -e "s/__CANONICAL_HOST__/${CANONICAL_HOST}/g" \
        "$TEMPLATE" > /etc/nginx/conf.d/default.conf
else
    if [ "$SERVER_NAME_VALUE" != "_" ]; then
        for token in $SERVER_NAME_VALUE; do
            if [ "$token" != "_" ] && ! is_valid_hostname "$token"; then
                echo "ERROR: Invalid SERVER_NAME token '${token}' in HTTP configuration." >&2
                exit 1
            fi
        done
    fi
    echo "HireLens Nginx: No TLS certificate mounted — starting HTTP-only configuration (HSTS disabled)."
    TEMPLATE="/etc/nginx/hirelens-templates/http.conf"
    sed "s/__SERVER_NAME__/${SERVER_NAME_VALUE}/g" "$TEMPLATE" > /etc/nginx/conf.d/default.conf
fi
