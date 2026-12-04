#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
COMPOSE_FILE="${REPO_ROOT}/deploy/docker-compose.yml"
ENV_FILE="${REPO_ROOT}/deploy/.env.example"

compose() {
  docker compose -f "${COMPOSE_FILE}" --env-file "${ENV_FILE}" "$@"
}

RESPONSE_BODY=""
RESPONSE_STATUS=""

cleanup() {
  compose down -v --remove-orphans >/dev/null 2>&1 || true
}
trap cleanup EXIT

request_json() {
  local method="$1"
  local url="$2"
  local body="${3:-}"
  local tmp_file
  local status

  tmp_file="$(mktemp)"
  if [[ -n "${body}" ]]; then
    status="$(curl -sS -o "${tmp_file}" -w "%{http_code}" -X "${method}" "${url}" \
      -H "Content-Type: application/json" \
      -d "${body}")"
  else
    status="$(curl -sS -o "${tmp_file}" -w "%{http_code}" -X "${method}" "${url}")"
  fi
  RESPONSE_BODY="$(cat "${tmp_file}")"
  rm -f "${tmp_file}"
  # Set globals instead of echoing: callers used to run this in $(...), a subshell,
  # so RESPONSE_BODY never reached them.
  RESPONSE_STATUS="${status}"
}

wait_for_http() {
  local name="$1"
  local url="$2"
  local max_seconds="${3:-90}"
  local started
  started="$(date +%s)"

  while true; do
    if curl -fsS "${url}" >/dev/null 2>&1; then
      echo "[ok] ${name} is healthy (${url})"
      return 0
    fi
    if (( "$(date +%s)" - started > max_seconds )); then
      echo "[error] Timeout waiting for ${name}: ${url}" >&2
      return 1
    fi
    sleep 2
  done
}

extract_json_number() {
  local key="$1"
  python3 -c '
import json
import sys

key = sys.argv[1]
obj = json.load(sys.stdin)
val = obj[key]
print(val)
' "${key}" <<<"${RESPONSE_BODY}"
}

extract_json_queue_metric() {
  local json_payload="$1"
  local metric="$2"
  python3 -c '
import json
import sys

metric = sys.argv[1]
obj = json.load(sys.stdin)
if metric == "messages":
    print(int(obj.get("messages", 0)))
elif metric == "deliver_get":
    print(int(obj.get("message_stats", {}).get("deliver_get", 0)))
else:
    raise SystemExit(f"unknown metric: {metric}")
' "${metric}" <<<"${json_payload}"
}

wait_for_log_pattern() {
  local service="$1"
  local pattern="$2"
  local max_seconds="${3:-60}"
  local started
  started="$(date +%s)"

  while true; do
    if grep -q "${pattern}" < <(compose logs --no-color "${service}"); then
      echo "[ok] Found log pattern in ${service}: ${pattern}"
      return 0
    fi
    if (( "$(date +%s)" - started > max_seconds )); then
      echo "[error] Timeout waiting for log pattern '${pattern}' in ${service}" >&2
      return 1
    fi
    sleep 2
  done
}

# Sets RESPONSE_STATUS, and RESPONSE_REPLAYED to whether the answer was marked Idempotent-Replayed.
authorize_with_key() {
  local key="$1"
  local headers_file
  headers_file="$(mktemp)"
  RESPONSE_STATUS="$(curl -sS -o /dev/null -D "${headers_file}" -w "%{http_code}" -X POST \
    "http://localhost:8082/credit-card-authorizer/authorize" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: ${key}" \
    -d '{"credit_card_number":"1234-5678-9012-3456"}')"
  if grep -qi '^Idempotent-Replayed: *true' "${headers_file}"; then
    RESPONSE_REPLAYED=true
  else
    RESPONSE_REPLAYED=false
  fi
  rm -f "${headers_file}"
}

wait_for_queue_consumption() {
  local max_seconds="${1:-60}"
  local started
  local queue_json
  local deliver_get
  local messages
  started="$(date +%s)"

  while true; do
    queue_json="$(curl -sS -u guest:guest http://localhost:15672/api/queues/%2F/warehouse_queue)"
    deliver_get="$(extract_json_queue_metric "${queue_json}" "deliver_get")"
    messages="$(extract_json_queue_metric "${queue_json}" "messages")"
    if [[ "${deliver_get}" -ge 1 && "${messages}" -eq 0 ]]; then
      echo "[ok] RabbitMQ queue consumed (deliver_get=${deliver_get}, messages=${messages})"
      return 0
    fi
    if (( "$(date +%s)" - started > max_seconds )); then
      echo "[error] Timeout waiting for queue consumption (deliver_get=${deliver_get}, messages=${messages})" >&2
      return 1
    fi
    sleep 2
  done
}

echo "[step] Starting core compose stack"
CREDIT_CARD_APPROVAL_RATE=1.0 \
PRODUCT_SERVICE_ERROR_RATE=0.0 \
APP_KV_ENABLED=false \
compose up -d --build

wait_for_http "shopping-cart-service" "http://localhost:8081/health"
wait_for_http "credit-card-authorizer" "http://localhost:8082/health"
wait_for_http "product-service" "http://localhost:8080/health"

echo "[step] Verifying shopping-cart -> CCA -> RabbitMQ -> warehouse-consumer flow"
request_json POST "http://localhost:8081/shopping-cart" '{"customer_id":1001}'
status="${RESPONSE_STATUS}"
if [[ "${status}" != "201" ]]; then
  echo "[error] create cart failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi
cart_id="$(extract_json_number "shopping_cart_id")"
echo "[ok] cart created: ${cart_id}"

request_json POST "http://localhost:8081/shopping-carts/${cart_id}/addItem" '{"product_id":101,"quantity":2}'
status="${RESPONSE_STATUS}"
if [[ "${status}" != "204" ]]; then
  echo "[error] add item failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi

request_json POST "http://localhost:8081/shopping-carts/${cart_id}/checkout" '{"credit_card_number":"1234-5678-9012-3456"}'
status="${RESPONSE_STATUS}"
if [[ "${status}" != "200" ]]; then
  echo "[error] checkout failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi
echo "[ok] checkout succeeded"

wait_for_log_pattern "credit-card-authorizer" "event=authorize_request"
wait_for_queue_consumption 60

echo "[step] Verifying a decision on an Idempotency-Key outlives a restart of credit-card-authorizer"
idempotency_key="integration-$(date +%s)-$$"
authorize_with_key "${idempotency_key}"
if [[ "${RESPONSE_STATUS}" != "200" || "${RESPONSE_REPLAYED}" != "false" ]]; then
  echo "[error] authorize with a new key: HTTP ${RESPONSE_STATUS}, replayed=${RESPONSE_REPLAYED}" >&2
  exit 1
fi

# A new container on the same volume, now declining everything: a 200 can only be the approval
# kept in the journal (docs/runbooks/failure-modes.md, "Payment idempotency").
CREDIT_CARD_APPROVAL_RATE=0.0 \
compose up -d --no-deps --force-recreate credit-card-authorizer
wait_for_http "credit-card-authorizer (recreated)" "http://localhost:8082/health"

authorize_with_key "${idempotency_key}"
if [[ "${RESPONSE_STATUS}" != "200" || "${RESPONSE_REPLAYED}" != "true" ]]; then
  echo "[error] after the restart the key's approval was not replayed: HTTP ${RESPONSE_STATUS}, replayed=${RESPONSE_REPLAYED}" >&2
  exit 1
fi
echo "[ok] the approval was replayed after the restart"

echo "[step] Verifying KV fallback when KV is enabled but unavailable"
APP_KV_ENABLED=true \
APP_KV_BASE_URL=http://127.0.0.1:65535 \
compose up -d --build --force-recreate shopping-cart-service

wait_for_http "shopping-cart-service (kv fallback mode)" "http://localhost:8081/health"

request_json POST "http://localhost:8081/shopping-cart" '{"customer_id":2002}'
status="${RESPONSE_STATUS}"
if [[ "${status}" != "201" ]]; then
  echo "[error] create cart (kv fallback) failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi
cart_id_kv="$(extract_json_number "shopping_cart_id")"
echo "[ok] cart created under kv fallback: ${cart_id_kv}"

request_json POST "http://localhost:8081/shopping-carts/${cart_id_kv}/addItem" '{"product_id":202,"quantity":1}'
status="${RESPONSE_STATUS}"
if [[ "${status}" != "204" ]]; then
  echo "[error] add item (kv fallback) failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi

request_json GET "http://localhost:8081/shopping-carts/${cart_id_kv}"
status="${RESPONSE_STATUS}"
if [[ "${status}" != "200" ]]; then
  echo "[error] get cart (kv fallback) failed: HTTP ${status}, body=${RESPONSE_BODY}" >&2
  exit 1
fi

# With KV unreachable no cart ID can be reserved, so the cart is kept in memory only and never
# saved (docs/runbooks/failure-modes.md, "Cart and Order IDs"); ShoppingCartService logs this.
wait_for_log_pattern "shopping-cart-service" "cart ${cart_id_kv} is kept in memory only"

echo "[ok] Compose integration suite passed"
