#!/usr/bin/env bash
# Send one signed request through the gateway.
#
#   examples/signed-request.sh [METHOD] [PATH[?QUERY]] [JSON_BODY]
#   examples/signed-request.sh                                   # GET /api/v1/api-keys
#   examples/signed-request.sh POST /api/v1/api-keys '{"clientId":"demo"}'
#
# Env: GATEWAY (http://localhost:18080), ACCESS_KEY, SECRET (the sample key test-access-key-002),
#      IDEMPOTENCY_KEY (random; set it to see a resend rejected with 409)
# Needs: curl, openssl.
#
# The signature is HMAC-SHA256, in hex, over six lines:
#   METHOD, PATH, QUERY (parameters sorted by name), IDEMPOTENCY_KEY, sha256(body) (empty without a body), TIMESTAMP
# Path and query are signed in decoded form. A JSON body is hashed in compact form with its keys in the
# order sent, so send it compact (as below) and the hash of what you send is the hash the gateway computes.
set -euo pipefail

GATEWAY="${GATEWAY:-http://localhost:18080}"
ACCESS_KEY="${ACCESS_KEY:-test-access-key-002}"
SECRET="${SECRET:-AES_ENCRYPTED_SECRET_KEY_002}"
METHOD="${1:-GET}"
TARGET="${2:-/api/v1/api-keys}"
BODY="${3:-}"

REQUEST_PATH="${TARGET%%\?*}"
QUERY=""; [[ "$TARGET" == *\?* ]] && QUERY="${TARGET#*\?}"
CANONICAL_QUERY=""
[ -n "$QUERY" ] && CANONICAL_QUERY="$(printf '%s' "$QUERY" | tr '&' '\n' | LC_ALL=C sort | paste -sd '&' -)"

IDEMPOTENCY_KEY="${IDEMPOTENCY_KEY:-$(openssl rand -hex 16)}"
SIGNED_DATE="$(date -u +%Y-%m-%dT%H:%M:%S+00:00)"
BODY_HASH=""
[ -n "$BODY" ] && BODY_HASH="$(printf '%s' "$BODY" | openssl dgst -sha256 -r | cut -d' ' -f1)"

SIGNATURE="$(printf '%s\n%s\n%s\n%s\n%s\n%s' "$METHOD" "$REQUEST_PATH" "$CANONICAL_QUERY" "$IDEMPOTENCY_KEY" "$BODY_HASH" "$SIGNED_DATE" \
  | openssl dgst -sha256 -hmac "$SECRET" -r | cut -d' ' -f1)"
AUTHORIZATION="algorithm=HmacSHA256, access-key=$ACCESS_KEY, signed-date=$SIGNED_DATE, signature=$SIGNATURE, idempotency-key=$IDEMPOTENCY_KEY"

ARGS=(-sS -X "$METHOD" "$GATEWAY$TARGET" -H "Authorization: $AUTHORIZATION" -w '\nHTTP %{http_code}\n')
[ -n "$BODY" ] && ARGS+=(-H 'Content-Type: application/json' --data-binary "$BODY")
curl "${ARGS[@]}"
