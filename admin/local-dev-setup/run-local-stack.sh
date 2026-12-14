#!/usr/bin/env bash
# run-local-stack.sh — local stack for admin-service: dependencies in Docker (deps/), the app on the host
# (or, optionally, in a container: compose profile "app", port 8098).
#
# Usage (from anywhere; on Windows use Git Bash or WSL):
#   ./run-local-stack.sh              # same as up
#   ./run-local-stack.sh up           # start the Docker dependencies, wait until healthy, load sample test data on a fresh DB
#   ./run-local-stack.sh up --app     # up, plus admin-service in a container (image from the last build), port 8098
#   ./run-local-stack.sh app up/down/build  # app container: start (= up --app) / stop and remove it / build the image only
#   ./run-local-stack.sh gateway [app/port] # point the API test rig gateway at the app container or a host port (default 8086)
#   ./run-local-stack.sh down         # stop and remove the containers; the DB and keystore volumes are kept
#   ./run-local-stack.sh wipe         # down + delete the DB and keystore volumes, then up (fresh DB, new keys, sample test data)
#   ./run-local-stack.sh status       # container status
#   ./run-local-stack.sh logs [svc]   # follow logs (default: keymanager)
#   ./run-local-stack.sh tokens       # regenerate the WireMock IAM tokens and token-stub data, reload WireMock, restart token-stub
#   ./run-local-stack.sh build        # Maven package admin-service (tests skipped)
#   ./run-local-stack.sh run [port]   # run the built jar against the stack (default port 8086; 8096 next to an IDE run)
#   ./run-local-stack.sh smoke [port] # check dependencies and the app (default port 8086)
#   ./run-local-stack.sh help

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_DIR="$SCRIPT_DIR/deps"
MAVEN_PARENT="$(cd "$SCRIPT_DIR/.." && pwd)"
APP_JAR_GLOB="$MAVEN_PARENT/admin-service/target/admin-service-*.jar"
APP_IMAGE="admin-service:local"
GATEWAY_FILE="$COMPOSE_DIR/wiremock/mappings/api-test-rig.json"

CONFIG_URI="http://localhost:51200/config"
WIREMOCK_URL="http://localhost:8083"
KEYMANAGER_URL="http://localhost:8089/v1/keymanager"
TOKEN_STUB_URL="http://localhost:8084"
AUDIT_STUB_URL="http://localhost:8085"
WEBSUB_STUB_URL="http://localhost:9191"
SMOKE_USER="globaladmin"

info() { printf '[INFO] %s\n' "$*"; }
fail() { printf '[ERROR] %s\n' "$*" >&2; exit 1; }

need_cmd() { command -v "$1" >/dev/null 2>&1 || fail "'$1' not found on PATH"; }

compose() {
  need_cmd docker
  docker info >/dev/null 2>&1 || fail "Docker is not running"
  docker compose -f "$COMPOSE_DIR/docker-compose.yml" "$@"
}

app_jar() {
  local jar
  jar="$(ls $APP_JAR_GLOB 2>/dev/null | grep -v -- '-sources\|-javadoc\|\.original' | head -n 1 || true)"
  [[ -n "$jar" ]] || fail "admin-service jar not found; run: $0 build"
  echo "$jar"
}

cmd_up() {
  local with_app=0
  case "${1:-}" in
    "") ;;
    --app) with_app=1 ;;
    *) fail "unknown option for up: $1 (only --app)" ;;
  esac
  # token-stub mounts keys/ read-only; create it as the user (Docker would create a missing one as root).
  mkdir -p "$SCRIPT_DIR/keys"
  if [[ "$with_app" == 1 ]]; then
    cmd_app_build
    info "Starting dependencies and admin-service (profile app)..."
    compose --profile app up -d --wait
  else
    info "Starting dependencies (postgres, config-server, token-stub, audit-stub, websub-stub, wiremock, keymanager)..."
    compose up -d --wait
  fi
  seed_sample_data
  compose --profile app ps
  if [[ "$with_app" == 1 ]]; then
    info "Ready. admin-service runs in Docker on http://localhost:8098 (check: $0 smoke 8098)."
    info "API test rigs: $0 gateway app; afterwards $0 gateway 8086"
  else
    info "Ready. Start admin-service from the IDE with:"
    info "  -Dspring.profiles.active=default,local -Dspring.cloud.config.uri=$CONFIG_URI"
  fi
}

# Image for the "app" profile: the CI Dockerfile (../admin-service/Dockerfile) with the jar of the last "build".
# The build context is only the Dockerfile and that jar (target/ also holds -sources and -javadoc jars, which the
# Dockerfile's COPY ./target/admin-service-*.jar would also match).
cmd_app_build() {
  local jar rel commit
  need_cmd tar
  jar="$(app_jar)"
  rel="target/$(basename "$jar")"
  commit="$(git -C "$SCRIPT_DIR" rev-parse HEAD 2>/dev/null || echo unknown)"
  compose version >/dev/null
  info "Building image $APP_IMAGE from $rel"
  tar -cf - -C "$MAVEN_PARENT/admin-service" Dockerfile "$rel" \
    | docker build -t "$APP_IMAGE" --build-arg SOURCE=local --build-arg COMMIT_HASH="$commit" \
        --build-arg COMMIT_ID="${commit:0:10}" --build-arg BUILD_TIME="$(date -u +%Y-%m-%d-%H-%M-%S)" -
}

cmd_app() {
  local sub="${1:-}"
  case "$sub" in
    up)    cmd_up --app ;;
    down)  compose --profile app rm -s -f admin-service ;;
    build) cmd_app_build ;;
    *) fail "usage: $0 app up|down|build" ;;
  esac
}

# Points the four gateway stubs of the API test rig (deps/wiremock/mappings/api-test-rig.json) at the app container
# ("app": http://admin-service:8098, on the compose network) or at a host port (http://host.docker.internal:<port>),
# then reloads WireMock. "gateway 8086" writes the committed value back into the four URLs (nothing else is restored).
cmd_gateway() {
  local target="${1:-8086}" url n
  if [[ "$target" == "app" ]]; then
    url="http://admin-service:8098"
  elif [[ "$target" =~ ^[0-9]+$ ]]; then
    url="http://host.docker.internal:$target"
  else
    fail "usage: $0 gateway [app|<host port>]"
  fi
  n="$(grep -cE '"proxyBaseUrl": "http://[A-Za-z0-9.:-]+"' "$GATEWAY_FILE" || true)"
  [[ "$n" == 4 ]] || fail "expected 4 gateway stubs in $GATEWAY_FILE, found $n"
  sed -E -i "s#(\"proxyBaseUrl\": \")http://[A-Za-z0-9.:-]+\"#\1$url\"#" "$GATEWAY_FILE"
  curl -fs -X POST "$WIREMOCK_URL/__admin/mappings/reset" >/dev/null || fail "WireMock not reachable; run: $0 up"
  info "API test rig gateway (4 stubs) -> $url; WireMock reloaded"
}

# Sample test data (deps/mosip-data) is loaded once, on a fresh database; later changes survive "up".
seed_sample_data() {
  local zones
  zones="$(compose exec -T postgres psql -U postgres -d mosip_master -tAc 'select count(*) from master.zone')"
  if [[ "${zones//[[:space:]]/}" == "0" ]]; then
    info "Loading sample test data (deps/mosip-data) into mosip_master..."
    compose --profile seed run --rm masterdata-loader
  fi
}

cmd_down() {
  compose --profile app down
}

cmd_wipe() {
  # The keystore holds the keys that mosip_keymgr points to; both volumes go in the same step.
  info "Removing the containers, the DB volume and the keystore volume..."
  compose --profile app down -v
  cmd_up
}

cmd_status() {
  compose --profile app ps
}

cmd_logs() {
  compose --profile app logs -f "${1:-keymanager}"
}

cmd_tokens() {
  need_cmd java
  (cd "$SCRIPT_DIR" && java tools/jwt/GenerateTokens.java)
  if curl -fs "$WIREMOCK_URL/__admin/health" >/dev/null 2>&1; then
    curl -fs -X POST "$WIREMOCK_URL/__admin/mappings/reset" >/dev/null
    info "WireMock reloaded the mappings"
  fi
  # token-stub reads deps/token-stub/users.json, clients.json, roles.json (and the key) at start.
  if docker compose -f "$COMPOSE_DIR/docker-compose.yml" restart token-stub >/dev/null 2>&1; then
    info "token-stub restarted"
  fi
}

cmd_build() {
  need_cmd mvn
  (cd "$MAVEN_PARENT" && mvn -pl admin-service -am package -DskipTests -Dgpg.skip=true)
}

cmd_run() {
  local port="${1:-8086}" jar
  need_cmd java
  jar="$(app_jar)"
  curl -fs "$CONFIG_URI/admin/default,local" >/dev/null 2>&1 || fail "config server not reachable; run: $0 up"
  info "Running $(basename "$jar") on port $port (Ctrl+C to stop)"
  java --add-modules=ALL-SYSTEM --add-opens=java.base/java.lang=ALL-UNNAMED \
    -Dspring.profiles.active=default,local \
    -Dspring.cloud.config.uri="$CONFIG_URI" \
    -Dserver.port="$port" \
    -jar "$jar"
}

check() {
  local name="$1" expected="$2" code
  shift 2
  code="$(curl -s -o /dev/null -w '%{http_code}' "$@" || true)"
  if [[ "$code" == "$expected" ]]; then
    printf '  [ OK ] %-45s %s\n' "$name" "$code"
  else
    printf '  [FAIL] %-45s %s (expected %s)\n' "$name" "$code" "$expected"
    SMOKE_FAILED=1
  fi
}

check_contains() {
  local name="$1" expected="$2" body
  shift 2
  body="$(curl -s "$@" || true)"
  if [[ "$body" == *"$expected"* ]]; then
    printf '  [ OK ] %-45s %s\n' "$name" "$expected"
  else
    printf '  [FAIL] %-45s missing %s\n' "$name" "$expected"
    SMOKE_FAILED=1
  fi
}

cmd_smoke() {
  local port="${1:-8086}" app="http://localhost:${1:-8086}" token
  SMOKE_FAILED=0
  info "Dependencies"
  check "config-server admin/default,local" 200 "$CONFIG_URI/admin/default,local"
  check "wiremock health" 200 "$WIREMOCK_URL/__admin/health"
  check "keymanager health" 200 "$KEYMANAGER_URL/actuator/health"
  check "keymanager KERNEL:SIGN certificate" 200 "$KEYMANAGER_URL/getCertificate?applicationId=KERNEL&referenceId=SIGN"
  check_contains "token-stub health (key matches JWKS)" '"mode":"signing"' "$TOKEN_STUB_URL/health"
  check_contains "rig login 000_pms-111999 via token-stub" '"access_token"' -X POST \
    "$WIREMOCK_URL/auth/realms/mosip/protocol/openid-connect/token" \
    -d 'grant_type=password&client_id=mosip-pms-client&username=000_pms-111999&password=local'
  check "audit-stub health" 200 "$AUDIT_STUB_URL/health"
  # An empty audit request: proves the WireMock route and the stub's validation without writing a row.
  check_contains "audit via WireMock (validation)" '"KER-AUD-001"' -X POST "$WIREMOCK_URL/v1/auditmanager/audits" \
    -H 'Content-Type: application/json' -d '{"request":{}}'
  check "websub-stub health" 200 "$WEBSUB_STUB_URL/health"
  # hub.mode=register: proves the WireMock route without writing to mosip_ida.
  check "websub hub via WireMock (register)" 202 -X POST "$WIREMOCK_URL/hub" \
    -d 'hub.mode=register&hub.topic=LOCAL_SMOKE_CHECK'

  token="$(curl -s -D - -o /dev/null -X POST "$WIREMOCK_URL/v1/authmanager/authenticate/internal/useridPwd" \
    -H 'Content-Type: application/json' -d "{\"request\":{\"userName\":\"$SMOKE_USER\"}}" \
    | awk 'tolower($1)=="authorization:" {print $2}' | tr -d '\r')"
  [[ -n "$token" ]] || { printf '  [FAIL] login %s on WireMock\n' "$SMOKE_USER"; SMOKE_FAILED=1; }

  info "admin-service on port $port"
  check "health" 200 "$app/v1/admin/actuator/health"
  check "masterdata languages (token)" 200 -H "Cookie: Authorization=$token" "$app/v1/masterdata/languages"
  check "masterdata languages (no token)" 401 "$app/v1/masterdata/languages"
  check "admin roles (token)" 200 -H "Cookie: Authorization=$token" "$app/v1/admin/roles"
  check_contains "sample test data: zone hierarchy (token)" '"code":"MOR"' -H "Cookie: Authorization=$token" \
    "$app/v1/masterdata/zones/hierarchy/eng"
  check "admin keymanager proxy KERNEL:SIGN (token)" 200 -H "Cookie: Authorization=$token" \
    "$app/v1/admin/keymanager/getCertificate?applicationId=KERNEL&referenceId=SIGN"

  [[ "$SMOKE_FAILED" == 0 ]] || fail "smoke checks failed"
  info "All smoke checks passed"
}

cmd_help() {
  sed -n '2,19p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

main() {
  local cmd="${1:-up}"
  [[ $# -gt 0 ]] && shift
  case "$cmd" in
    up)     cmd_up "$@" ;;
    app)    cmd_app "$@" ;;
    gateway) cmd_gateway "$@" ;;
    down)   cmd_down ;;
    wipe)   cmd_wipe ;;
    status) cmd_status ;;
    logs)   cmd_logs "$@" ;;
    tokens) cmd_tokens ;;
    build)  cmd_build ;;
    run)    cmd_run "$@" ;;
    smoke)  cmd_smoke "$@" ;;
    help|-h|--help) cmd_help ;;
    *) cmd_help; fail "unknown command: $cmd" ;;
  esac
}

main "$@"
