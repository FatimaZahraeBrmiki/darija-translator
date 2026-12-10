#!/usr/bin/env bash
# End-to-end smoke test for a running Darija Translator server.
#
# Usage:
#   bash scripts/smoke-test.sh
#   DARIJA_BASE_URL=http://localhost:8080 DARIJA_USERNAME=darija DARIJA_PASSWORD=darija123 bash scripts/smoke-test.sh
#
# Requires curl. Exits non-zero if any check fails.

set -u

BASE_URL="${DARIJA_BASE_URL:-http://localhost:8080}"
USERNAME="${DARIJA_USERNAME:-darija}"
PASSWORD="${DARIJA_PASSWORD:-darija123}"
TMP_DIR="$(mktemp -d)"
PASS=0
FAIL=0

cleanup() {
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

green() { printf '\033[32m%s\033[0m\n' "$1"; }
red() { printf '\033[31m%s\033[0m\n' "$1"; }

check() {
  local name="$1"
  local condition="$2"
  if [ "$condition" = "0" ]; then
    green "PASS  $name"
    PASS=$((PASS + 1))
  else
    red "FAIL  $name"
    FAIL=$((FAIL + 1))
  fi
}

status() {
  curl -s -D "$TMP_DIR/headers" -o "$TMP_DIR/body" -w '%{http_code}' "$@" --max-time 15 || echo "000"
}

echo "Darija Translator smoke test against $BASE_URL"
echo

# 1. Public health endpoint
CODE=$(status "$BASE_URL/health")
check "GET /health returns 200" "$([ "$CODE" = "200" ]; echo $?)"
if [ "$CODE" = "200" ]; then
  grep -q '"promptVersion"' "$TMP_DIR/body"
  check "health exposes the prompt version" "$?"
fi

# 2. Protected endpoint without credentials
CODE=$(status -H 'Content-Type: application/json' -d '{"text":"Good morning"}' \
  "$BASE_URL/api/translator/translate")
check "POST translate without auth returns 401" "$([ "$CODE" = "401" ]; echo $?)"

if [ "$CODE" = "401" ]; then
  grep -qi '^www-authenticate: Basic' "$TMP_DIR/headers" 2>/dev/null
  check "401 includes WWW-Authenticate: Basic" "$?"
fi

# 3. Invalid credentials
CODE=$(status -u "$USERNAME:definitely-wrong" -H 'Content-Type: application/json' \
  -d '{"text":"Good morning"}' "$BASE_URL/api/translator/translate")
check "POST translate with invalid credentials returns 401" "$([ "$CODE" = "401" ]; echo $?)"

# 4. Valid translation
CODE=$(status -u "$USERNAME:$PASSWORD" -H 'Content-Type: application/json' \
  -d '{"text":"Good morning! How are you?","sourceLanguage":"English"}' \
  "$BASE_URL/api/translator/translate")
check "POST translate with valid credentials returns 200" "$([ "$CODE" = "200" ]; echo $?)"
if [ "$CODE" = "200" ]; then
  grep -q '"translation"' "$TMP_DIR/body"
  check "response contains a translation field" "$?"
  grep -qi 'ary' "$TMP_DIR/body"
  check "response targets Darija (ary)" "$?"
fi

# 5. Validation error
CODE=$(status -u "$USERNAME:$PASSWORD" -H 'Content-Type: application/json' \
  -d '{"text":"   "}' "$BASE_URL/api/translator/translate")
check "blank text returns 400" "$([ "$CODE" = "400" ]; echo $?)"

# 6. CORS preflight
CODE=$(status -X OPTIONS \
  -H 'Origin: chrome-extension://smoketest' \
  -H 'Access-Control-Request-Method: POST' \
  -H 'Access-Control-Request-Headers: authorization,content-type' \
  "$BASE_URL/api/translator/translate")
check "CORS preflight returns 204" "$([ "$CODE" = "204" ]; echo $?)"

# 7. Secured info endpoint
CODE=$(status -u "$USERNAME:$PASSWORD" "$BASE_URL/api/translator/info")
check "GET /api/translator/info returns 200" "$([ "$CODE" = "200" ]; echo $?)"
if [ "$CODE" = "200" ]; then
  grep -q '"promptVersion"' "$TMP_DIR/body"
  check "info exposes the prompt version" "$?"
  grep -q '"provider"' "$TMP_DIR/body"
  check "info exposes the active provider" "$?"
fi

echo
echo "Result: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
