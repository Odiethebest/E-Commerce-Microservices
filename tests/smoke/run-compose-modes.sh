#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
BASE_COMPOSE="${REPO_ROOT}/deploy/docker-compose.kv.yml"
LF_OVERLAY="${REPO_ROOT}/deploy/docker-compose.leader-follower.yml"
LL_OVERLAY="${REPO_ROOT}/deploy/docker-compose.leaderless.yml"
ENV_FILE="${REPO_ROOT}/deploy/.env.example"

RESPONSE_BODY=""
RESPONSE_STATUS=""

compose_mode() {
  local overlay="$1"
  shift
  docker compose -f "${BASE_COMPOSE}" -f "${overlay}" --env-file "${ENV_FILE}" "$@"
}

cleanup() {
  compose_mode "${LF_OVERLAY}" down -v --remove-orphans >/dev/null 2>&1 || true
  compose_mode "${LL_OVERLAY}" down -v --remove-orphans >/dev/null 2>&1 || true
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

extract_json_value() {
  local key="$1"
  python3 -c '
import json
import sys

key = sys.argv[1]
obj = json.load(sys.stdin)
print(obj.get(key))
' "${key}" <<<"${RESPONSE_BODY}"
}

wait_for_node() {
  local port="$1"
  local name="$2"
  local max_seconds="${3:-90}"
  local started
  local status
  started="$(date +%s)"

  while true; do
    status="$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${port}/local_read?key=__smoke__" || true)"
    if [[ "${status}" == "200" || "${status}" == "404" ]]; then
      echo "[ok] ${name} is reachable on port ${port}"
      return 0
    fi
    if (( "$(date +%s)" - started > max_seconds )); then
      echo "[error] Timeout waiting for ${name} on port ${port}" >&2
      return 1
    fi
    sleep 2
  done
}

wait_for_all_nodes() {
  wait_for_node 8080 "node1"
  wait_for_node 8081 "node2"
  wait_for_node 8082 "node3"
  wait_for_node 8083 "node4"
  wait_for_node 8084 "node5"
}

assert_status() {
  local got="$1"
  local expected="$2"
  local context="$3"
  if [[ "${got}" != "${expected}" ]]; then
    echo "[error] ${context} expected HTTP ${expected}, got ${got}. body=${RESPONSE_BODY}" >&2
    exit 1
  fi
}

echo "[step] Leader-follower smoke"
compose_mode "${LF_OVERLAY}" up -d --build
wait_for_all_nodes

request_json PUT "http://localhost:8080/kv" '{"key":"smoke-lf","value":"v1"}'
status="${RESPONSE_STATUS}"
assert_status "${status}" "201" "leader write"

request_json GET "http://localhost:8080/kv?key=smoke-lf"
status="${RESPONSE_STATUS}"
assert_status "${status}" "200" "leader read"
lf_leader_value="$(extract_json_value "value")"
if [[ "${lf_leader_value}" != "v1" ]]; then
  echo "[error] leader-follower leader read expected value v1, got ${lf_leader_value}" >&2
  exit 1
fi

request_json GET "http://localhost:8081/local_read?key=smoke-lf"
status="${RESPONSE_STATUS}"
assert_status "${status}" "200" "follower local read"
lf_follower_value="$(extract_json_value "value")"
if [[ "${lf_follower_value}" != "v1" ]]; then
  echo "[error] leader-follower follower read expected value v1, got ${lf_follower_value}" >&2
  exit 1
fi

request_json PUT "http://localhost:8081/kv" '{"key":"smoke-lf-follower","value":"x"}'
status="${RESPONSE_STATUS}"
assert_status "${status}" "503" "follower direct write rejection"

compose_mode "${LF_OVERLAY}" down -v --remove-orphans

echo "[step] Leaderless smoke"
compose_mode "${LL_OVERLAY}" up -d --build
wait_for_all_nodes

request_json PUT "http://localhost:8080/kv" '{"key":"smoke-ll-a","value":"v2"}'
status="${RESPONSE_STATUS}"
assert_status "${status}" "201" "leaderless node1 write"

request_json GET "http://localhost:8082/local_read?key=smoke-ll-a"
status="${RESPONSE_STATUS}"
assert_status "${status}" "200" "leaderless node3 local read"
ll_value_a="$(extract_json_value "value")"
if [[ "${ll_value_a}" != "v2" ]]; then
  echo "[error] leaderless replicated read expected value v2, got ${ll_value_a}" >&2
  exit 1
fi

request_json PUT "http://localhost:8083/kv" '{"key":"smoke-ll-b","value":"v3"}'
status="${RESPONSE_STATUS}"
assert_status "${status}" "201" "leaderless node4 write"

request_json GET "http://localhost:8081/kv?key=smoke-ll-b"
status="${RESPONSE_STATUS}"
assert_status "${status}" "200" "leaderless node2 read"
ll_value_b="$(extract_json_value "value")"
if [[ "${ll_value_b}" != "v3" ]]; then
  echo "[error] leaderless read expected value v3, got ${ll_value_b}" >&2
  exit 1
fi

echo "[ok] KV compose mode smoke tests passed"
