#!/usr/bin/env bash
# Boots the app twice against the SAME database and exercises the note REST API on each boot.
#
# Why this exists: a GraalVM native image can boot fine and still crash later, when some code
# path reflectively touches a type with no reachability metadata (Liquibase checksum validation
# on the 2nd boot; Jackson serialising NoteEvent records on the first note write). A boot-only
# check passed before both production outages - see CLAUDE.md "GraalVM reflection gaps".
#
# It also fakes Ollama (embeddings + streaming chat) so the /chat path - Spring AI advisors, the
# JDBC-backed conversation memory, the vector store - runs for real inside the image, and checks
# on the 2nd boot that the 1st boot's conversation was remembered (memory survives a restart).
#
# And it checks the in-process notes -> chat seam (Spring Modulith's event publication registry
# plus @ApplicationModuleListener): a note's updated content must reach the embedding model, show
# up in what /chat retrieves, and disappear from it after the note is deleted - all through the
# running binary, since the registry serialises events with Jackson and runs listeners on another
# thread, exactly the kind of path a native image can get wrong without failing to boot.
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
APP_PID=""; ISSUER_PID=""; OLLAMA_PID=""; CID=""

cleanup() {
  [ -n "$CID" ] && "$ENGINE" rm -f "$CID" >/dev/null 2>&1 || true
  [ -n "$APP_PID" ] && kill "$APP_PID" 2>/dev/null || true
  [ -n "$ISSUER_PID" ] && kill "$ISSUER_PID" 2>/dev/null || true
  [ -n "$OLLAMA_PID" ] && kill "$OLLAMA_PID" 2>/dev/null || true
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

# --- a fake Ollama: deterministic 768-dim embeddings (the vector_store column is vector(768)) and a
# streamed (NDJSON, chunked) chat reply. It records the last chat request so we can assert on the
# conversation history the app sent.
OLLAMA_PORT=11499
python3 - "$WORK" "$OLLAMA_PORT" >"$WORK/fake-ollama.log" 2>&1 <<'PY' &
import http.server, json, random, sys, time
work, port = sys.argv[1], int(sys.argv[2])
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def _json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_POST(self):
        if "chunked" in (self.headers.get("Transfer-Encoding") or "").lower():
            raw = b""
            while True:
                size = int(self.rfile.readline().split(b";")[0].strip() or b"0", 16)
                if size == 0:
                    self.rfile.readline(); break
                raw += self.rfile.read(size); self.rfile.readline()
        else:
            raw = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        print("POST", self.path, raw[:300], file=sys.stderr, flush=True)
        req = json.loads(raw or b"{}")
        if self.path == "/api/embed":
            inputs = req.get("input", [])
            inputs = [inputs] if isinstance(inputs, str) else inputs
            vecs = []
            for t in inputs:
                # Every text gets nearly the same vector (a shared base plus a little per-text noise), so
                # cosine similarity is ~1 for any pair. Fully random vectors made retrieval a coin flip:
                # pgvector's default threshold keeps only positively-correlated rows, and the smoke test
                # now asserts that an indexed note is (and a deleted one is not) retrieved into the prompt.
                base = random.Random("smoke-base")
                rnd = random.Random(t)
                vecs.append([base.uniform(-1, 1) + rnd.uniform(-0.01, 0.01) for _ in range(768)])
            self._json({"model": req.get("model"), "embeddings": vecs, "total_duration": 1, "load_duration": 1, "prompt_eval_count": 1})
        elif self.path == "/api/chat":
            open(work + "/ollama-chat-last.json", "w").write(json.dumps(req))
            self.send_response(200); self.send_header("Content-Type", "application/x-ndjson")
            self.send_header("Transfer-Encoding", "chunked"); self.end_headers()
            def chunk(o):
                b = (json.dumps(o) + "\n").encode()
                self.wfile.write(b"%x\r\n" % len(b) + b + b"\r\n"); self.wfile.flush()
            ts = "2026-01-01T00:00:00Z"
            for word in ("smoke-reply ", "from ", "fake-ollama"):
                chunk({"model": req.get("model"), "created_at": ts, "message": {"role": "assistant", "content": word}, "done": False})
            chunk({"model": req.get("model"), "created_at": ts, "message": {"role": "assistant", "content": ""}, "done": True,
                   "done_reason": "stop", "total_duration": 1, "load_duration": 1, "prompt_eval_count": 1, "prompt_eval_duration": 1,
                   "eval_count": 3, "eval_duration": 1})
            self.wfile.write(b"0\r\n\r\n"); self.wfile.flush()
        else:
            self._json({"error": "unsupported " + self.path}, 404)
    def do_GET(self):
        self._json({"models": []})
    def log_message(self, *a): pass
http.server.ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
PY
OLLAMA_PID=$!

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
  SPRING_AI_OLLAMA_BASE_URL=http://127.0.0.1:${OLLAMA_PORT}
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

fail() { echo "::error::$*"; [ -n "$CID" ] && "$ENGINE" logs "$CID" >"$LOG" 2>&1 || true; echo "----- app log: exceptions -----"; grep -E "(Exception|Error)[:)]|Caused by|ERROR|WARN" "$LOG" | cut -c1-400 | head -n 40; echo "----- app log (tail) -----"; tail -n 80 "$LOG" | cut -c1-300 2>/dev/null || true; echo "----- fake-ollama log -----"; tail -n 20 "$WORK/fake-ollama.log" 2>/dev/null | cut -c1-300 || true
  echo "----- context in the last chat prompt -----"
  python3 -c 'import json,sys; m=json.load(open(sys.argv[1]))["messages"]; print(len(m),"messages; roles:",[x["role"] for x in m]); print(m[0]["content"][-1500:])' "$WORK/ollama-chat-last.json" 2>/dev/null || true
  exit 1; }

# Polls (up to 30s) until the given command succeeds; the notes -> chat index update is asynchronous.
wait_for() {
  local what="$1"; shift
  for _ in $(seq 1 60); do if "$@"; then return 0; fi; sleep 0.5; done
  fail "timed out waiting for: ${what}"
}

chat_once() {  # $1 = message; leaves the model's view of the request in ollama-chat-last.json
  curl -s -N -m 60 -o "$WORK/chat.out" -X POST "http://127.0.0.1:${APP_PORT}/chat" \
    -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' -H 'Content-Type: application/json' -H 'Accept: text/event-stream' \
    -d "{\"message\":\"$1\"}" || true
  grep -q "smoke-reply" "$WORK/chat.out"
}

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
  marker="indexed-marker-${boot}-$(date +%s%N)"
  code="$(curl -s -o "$WORK/update.json" -w '%{http_code}' -X PUT "http://127.0.0.1:${APP_PORT}/notes/${id}" \
    -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' -H 'Content-Type: application/json' \
    -d "{\"title\":\"${title}-updated\",\"content\":\"${marker}\"}")"
  [[ "$code" =~ ^2 ]] || { cat "$WORK/update.json" 2>/dev/null; fail "PUT /notes/${id} returned ${code} on boot ${boot}"; }

  curl -sf "http://127.0.0.1:${APP_PORT}/notes/${id}/events" -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' >"$WORK/events.json" \
    || fail "GET /notes/${id}/events failed on boot ${boot}"
  grep -q 'NoteUpdated\|Updated' "$WORK/events.json" || fail "event history missing the update on boot ${boot}: $(cat "$WORK/events.json")"

  # notes -> chat: the update's NEW content (not the create's) must be what gets embedded.
  embedded() { grep -q "$marker" "$WORK/fake-ollama.log"; }
  wait_for "updated note content to reach the embedding model (notes -> chat event flow)" embedded

  # /chat: streamed reply via the fake Ollama; exercises the advisor + conversation memory.
  question="smoke question from boot ${boot}"
  code="$(curl -s -N -m 60 -o "$WORK/chat.out" -w '%{http_code}' -X POST "http://127.0.0.1:${APP_PORT}/chat" \
    -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1' -H 'Content-Type: application/json' -H 'Accept: text/event-stream' \
    -d "{\"message\":\"${question}\"}")" || true
  grep -q "smoke-reply" "$WORK/chat.out" || { echo "fake-ollama log:"; cat "$WORK/fake-ollama.log" 2>/dev/null | tail -5; stop_app; fail "POST /chat on boot ${boot} returned ${code} without the fake model output: $(head -c 400 "$WORK/chat.out")"; }
  # The embedding request is logged just before the vector_store row commits, so poll for retrieval too.
  retrieved() { chat_once "smoke question from boot ${boot} retrieval check" && grep -q "$marker" "$WORK/ollama-chat-last.json"; }
  wait_for "the indexed note to be retrieved into the chat prompt" retrieved
  if [ "$boot" = "2" ]; then
    # The history the app sent to the model must include boot 1's question: memory survived the restart.
    grep -q "smoke question from boot 1" "$WORK/ollama-chat-last.json" || fail "boot 2 chat request did not carry boot 1's conversation history (memory lost across restart)"
  fi

  code="$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "http://127.0.0.1:${APP_PORT}/notes/${id}" -H "Authorization: Bearer ${TOKEN}" -H 'API-Version: 1')"
  [[ "$code" =~ ^2 ]] || fail "DELETE /notes/${id} returned ${code} on boot ${boot}"

  # notes -> chat: the deleted note must leave the index, i.e. stop being retrieved into the prompt.
  # (Polling with chat requests; every message keeps the "smoke question from boot N" prefix so the
  # memory check above still matches whatever the history compaction keeps.)
  not_retrieved() { chat_once "smoke question from boot ${boot} after delete" && ! grep -q "$marker" "$WORK/ollama-chat-last.json"; }
  wait_for "the deleted note to leave the chat index (notes -> chat event flow)" not_retrieved

  sleep 3  # let async Rabbit publish/listen paths run, they are where serialisation happens
  stop_app
  if grep -E "UnsupportedFeatureError|Cannot reflectively|Record components not available|must be included in the reflection configuration|NoClassDefFoundError" "$LOG"; then
    fail "reflection/native-image error in boot ${boot} log (matched above)"
  fi
  echo "boot ${boot}: create/update/history/chat/delete OK, no reflection errors"
done
echo "SMOKE TEST PASSED (2 boots on one database)"
