#!/usr/bin/env bash
# Boots the app twice against the SAME database and exercises the note REST API on each boot.
#
# Why this exists: a GraalVM native image can boot fine and still crash later, when some code
# path reflectively touches a type with no reachability metadata (Liquibase checksum validation
# on the 2nd boot; Jackson serialising NoteEvent records on the first note write). A boot-only
# check passed before both production outages - see CLAUDE.md "GraalVM reflection gaps".
#
# Usage: smoke-test.sh <image | jar:/path/to/app.jar>
# Requires: Postgres (db spring_notes, user postgres, trust auth i.e. no password) on :5432
#           and RabbitMQ on :5672,
#           docker or podman, openssl, python3, curl.
set -euo pipefail

TARGET="${1:?usage: smoke-test.sh <image | jar:/path/app.jar>}"
ENGINE="${CONTAINER_ENGINE:-docker}"
WORK="$(mktemp -d)"
ISSUER_PORT=9099
APP_PORT=8080
ISSUER="http://127.0.0.1:${ISSUER_PORT}/issuer"
APP_PID=""; ISSUER_PID=""; CID=""

cleanup() {
  [ -n "$CID" ] && "$ENGINE" rm -f "$CID" >/dev/null 2>&1 || true
  [ -n "$APP_PID" ] && kill "$APP_PID" 2>/dev/null || true
  [ -n "$ISSUER_PID" ] && kill "$ISSUER_PID" 2>/dev/null || true
  rm -rf "$WORK"
}
trap cleanup EXIT

b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# --- a throwaway OIDC issuer: discovery doc + JWKS, so the app's JwtDecoder can validate our token
openssl genrsa -out "$WORK/key.pem" 2048 2>/dev/null
MOD_HEX="$(openssl rsa -in "$WORK/key.pem" -noout -modulus 2>/dev/null | cut -d= -f2)"
N="$(printf '%s' "$MOD_HEX" | xxd -r -p | b64url)"
E="AQAB"
mkdir -p "$WORK/www/issuer/.well-known"
cat > "$WORK/www/issuer/.well-known/openid-configuration" <<JSON
{"issuer":"${ISSUER}","jwks_uri":"${ISSUER}/jwks.json","subject_types_supported":["public"],"id_token_signing_alg_values_supported":["RS256"]}
JSON
cat > "$WORK/www/issuer/jwks.json" <<JSON
{"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"smoke","n":"${N}","e":"${E}"}]}
JSON
# (http.server would serve the extensionless discovery doc as application/octet-stream, which
# Spring Security refuses to parse - so serve everything as JSON explicitly.)
python3 - "$WORK/www" "$ISSUER_PORT" >/dev/null 2>&1 <<'PY' &
import http.server, os, sys
root, port = sys.argv[1], int(sys.argv[2])
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        path = os.path.join(root, self.path.lstrip("/"))
        if os.path.isfile(path):
            body = open(path, "rb").read()
            self.send_response(200); self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
    def log_message(self, *a): pass
http.server.HTTPServer(("127.0.0.1", port), H).serve_forever()
PY
ISSUER_PID=$!

now=$(date +%s)
HEADER="$(printf '{"alg":"RS256","typ":"JWT","kid":"smoke"}' | b64url)"
PAYLOAD="$(printf '{"iss":"%s","sub":"smoke-test-user","iat":%s,"exp":%s}' "$ISSUER" "$now" "$((now + 3600))" | b64url)"
SIG="$(printf '%s.%s' "$HEADER" "$PAYLOAD" | openssl dgst -sha256 -sign "$WORK/key.pem" | b64url)"
TOKEN="${HEADER}.${PAYLOAD}.${SIG}"

for i in $(seq 1 20); do curl -sf "${ISSUER}/.well-known/openid-configuration" >/dev/null && break; sleep 0.5; done

ENV_ARGS=(
  SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/spring_notes
  SPRING_DATASOURCE_USERNAME=postgres
  SPRING_RABBITMQ_HOST=127.0.0.1
  SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI="$ISSUER"
  MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT=http://127.0.0.1:1/v1/traces
  MANAGEMENT_OTLP_METRICS_EXPORT_ENABLED=false
)

start_app() {
  LOG="$WORK/app-$1.log"
  if [[ "$TARGET" == jar:* ]]; then
    env "${ENV_ARGS[@]}" java -jar "${TARGET#jar:}" >"$LOG" 2>&1 &
    APP_PID=$!
  else
    local args=(); for e in "${ENV_ARGS[@]}"; do args+=(-e "$e"); done
    CID="$("$ENGINE" run -d --network host "${args[@]}" "$TARGET")"
  fi
}

stop_app() {
  if [ -n "$CID" ]; then "$ENGINE" logs "$CID" >"$LOG" 2>&1 || true; "$ENGINE" rm -f "$CID" >/dev/null; CID=""
  else kill "$APP_PID" 2>/dev/null || true; wait "$APP_PID" 2>/dev/null || true; APP_PID=""; fi
}

fail() { echo "::error::$*"; echo "----- app log (tail) -----"; tail -n 60 "$LOG" 2>/dev/null || true; exit 1; }

for boot in 1 2; do
  echo "=== boot $boot ==="
  start_app "$boot"

  up=""
  for i in $(seq 1 90); do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${APP_PORT}/actuator/health" || true)" = "200" ]; then up=1; break; fi
    if [ -n "$CID" ] && [ -z "$("$ENGINE" ps -q --filter "id=$CID")" ]; then "$ENGINE" logs "$CID" >"$LOG" 2>&1 || true; fail "container exited during boot $boot"; fi
    if [ -n "$APP_PID" ] && ! kill -0 "$APP_PID" 2>/dev/null; then fail "app exited during boot $boot"; fi
    sleep 2
  done
  if [ -z "$up" ]; then [ -n "$CID" ] && "$ENGINE" logs "$CID" >"$LOG" 2>&1 || true; fail "app never became healthy on boot $boot (hang with no output? see CLAUDE.md: extract binary and strace)"; fi
  echo "healthy"

  title="smoke-boot-${boot}-$(date +%s)"
  code="$(curl -s -o "$WORK/create.json" -w '%{http_code}' -X POST "http://127.0.0.1:${APP_PORT}/notes" \
    -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' -H 'Content-Type: application/json' \
    -d "{\"title\":\"${title}\",\"content\":\"native smoke test\",\"type\":\"TEXT\",\"items\":[]}")"
  [ "$code" = "201" ] || { cat "$WORK/create.json" 2>/dev/null; fail "POST /notes returned ${code} on boot ${boot} (expected 201)"; }

  id="$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["id"])' "$WORK/create.json")"
  code="$(curl -s -o "$WORK/update.json" -w '%{http_code}' -X PUT "http://127.0.0.1:${APP_PORT}/notes/${id}" \
    -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' -H 'Content-Type: application/json' \
    -d "{\"title\":\"${title}-updated\",\"content\":\"updated\"}")"
  [[ "$code" =~ ^2 ]] || { cat "$WORK/update.json" 2>/dev/null; fail "PUT /notes/${id} returned ${code} on boot ${boot}"; }

  curl -sf "http://127.0.0.1:${APP_PORT}/notes/${id}/events" -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' >"$WORK/events.json" \
    || fail "GET /notes/${id}/events failed on boot ${boot}"
  grep -q 'NoteUpdated\|Updated' "$WORK/events.json" || fail "event history missing the update on boot ${boot}: $(cat "$WORK/events.json")"

  code="$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "http://127.0.0.1:${APP_PORT}/notes/${id}" -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1')"
  [[ "$code" =~ ^2 ]] || fail "DELETE /notes/${id} returned ${code} on boot ${boot}"

  sleep 3  # let async Rabbit publish/listen paths run, they are where serialisation happens
  stop_app
  if grep -E "UnsupportedFeatureError|Cannot reflectively|Record components not available|must be included in the reflection configuration|NoClassDefFoundError" "$LOG"; then
    fail "reflection/native-image error in boot ${boot} log (matched above)"
  fi
  echo "boot ${boot}: create/update/history/delete OK, no reflection errors"
done
echo "SMOKE TEST PASSED (2 boots on one database)"
