#!/usr/bin/env bash
# Runs entirely on the EC2 load tester.
# Executes the full experiment matrix by reconfiguring KV nodes over SSH, then running load tests.
# Intended usage:
#   screen -S exp
#   bash /opt/cs6650-a4/remote-runner.sh | tee /opt/cs6650-a4/runner.log

set -euo pipefail

KEY="${KEY:-/opt/cs6650-a4/key}"
APP_DIR="${APP_DIR:-/opt/cs6650-a4}"
CLUSTER_ENV="${CLUSTER_ENV:-${APP_DIR}/cluster.env}"
RESULTS_BASE="${RESULTS_BASE:-${APP_DIR}/results}"
SSH_USER="${SSH_USER:-ec2-user}"
THREADS="${THREADS:-32}"
DURATION_SECONDS="${DURATION_SECONDS:-600}"
KEY_SPACE="${KEY_SPACE:-100}"
CONFIGS="${CONFIGS:-w5r1 w3r3 w1r5 leaderless}"
RATIOS="${RATIOS:-0.01 0.10 0.50 0.90}"

if [[ ! -f "${KEY}" ]]; then
  echo "Missing SSH key: ${KEY}" >&2
  exit 1
fi
chmod 400 "${KEY}"

if [[ ! -f "${CLUSTER_ENV}" ]]; then
  echo "Missing cluster metadata file: ${CLUSTER_ENV}" >&2
  echo "Run infra/scripts/deploy-aws.sh first to generate ${APP_DIR}/cluster.env" >&2
  exit 1
fi

# shellcheck disable=SC1090
source "${CLUSTER_ENV}"

if [[ -z "${KV_PRIVATE_CSV:-}" ]]; then
  echo "KV_PRIVATE_CSV not set in ${CLUSTER_ENV}" >&2
  exit 1
fi

IFS=',' read -r -a KV_PRIVATE <<< "${KV_PRIVATE_CSV}"
if [[ "${#KV_PRIVATE[@]}" -ne 5 ]]; then
  echo "Expected exactly 5 KV private IPs, got ${#KV_PRIVATE[@]}" >&2
  exit 1
fi

FOLLOWER_URLS=""
for i in 1 2 3 4; do
  url="http://${KV_PRIVATE[$i]}:8080"
  if [[ -n "${FOLLOWER_URLS}" ]]; then
    FOLLOWER_URLS="${FOLLOWER_URLS},${url}"
  else
    FOLLOWER_URLS="${url}"
  fi
done

ssh_kv() {
  local ip="$1"
  shift
  ssh -i "${KEY}" -o StrictHostKeyChecking=accept-new -o ConnectTimeout=15 "${SSH_USER}@${ip}" "$@"
}

log() {
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

deploy_config() {
  local config="$1"
  local wq
  local rq
  local mode

  case "${config}" in
    w5r1) mode=leader-follower; wq=5; rq=1 ;;
    w3r3) mode=leader-follower; wq=3; rq=3 ;;
    w1r5) mode=leader-follower; wq=1; rq=5 ;;
    leaderless) mode=leaderless; wq=5; rq=1 ;;
    *)
      echo "Unsupported config: ${config}" >&2
      exit 1
      ;;
  esac

  log "Deploying config: ${config} (mode=${mode}, W=${wq}, R=${rq})"

  for i in 0 1 2 3 4; do
    local ip="${KV_PRIVATE[$i]}"
    local role
    local follower_env=""
    local peer_env=""

    if [[ "${mode}" == "leader-follower" ]]; then
      if [[ "${i}" -eq 0 ]]; then
        role="leader"
        follower_env="Environment=FOLLOWER_URLS=${FOLLOWER_URLS}"
      else
        role="follower"
      fi
    else
      role="peer"
      local peers=""
      for j in 0 1 2 3 4; do
        if [[ "${j}" -ne "${i}" ]]; then
          peer_url="http://${KV_PRIVATE[$j]}:8080"
          if [[ -n "${peers}" ]]; then
            peers="${peers},${peer_url}"
          else
            peers="${peer_url}"
          fi
        fi
      done
      peer_env="Environment=PEER_URLS=${peers}"
    fi

    log "  node $((i + 1)) (${ip}) role=${role}"
    ssh_kv "${ip}" "sudo tee /etc/systemd/system/cs6650-kv-node.service > /dev/null" <<EOF
[Unit]
Description=CS6650 Assignment 4 KV Node
After=network-online.target
Wants=network-online.target

[Service]
User=${SSH_USER}
WorkingDirectory=${APP_DIR}
Environment=PORT=8080
Environment=ROLE=${role}
${follower_env}
${peer_env}
Environment=WRITE_QUORUM_SIZE=${wq}
Environment=READ_QUORUM_SIZE=${rq}
ExecStart=/usr/bin/java -jar ${APP_DIR}/kv-node.jar
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF
    ssh_kv "${ip}" "sudo systemctl daemon-reload && sudo systemctl restart cs6650-kv-node"
  done

  log "Waiting 12 seconds for KV nodes to initialize..."
  sleep 12
}

ratio_label() {
  case "$1" in
    0.01|.01) echo "1" ;;
    0.10|0.1|.10|.1) echo "10" ;;
    0.50|0.5|.50|.5) echo "50" ;;
    0.90|0.9|.90|.9) echo "90" ;;
    *)
      echo "Unsupported ratio: $1" >&2
      exit 1
      ;;
  esac
}

run_test() {
  local config="$1"
  local ratio="$2"
  local label
  local mode
  local result_dir
  local raw
  local final

  label="$(ratio_label "${ratio}")"
  if [[ "${config}" == "leaderless" ]]; then
    mode="leaderless"
  else
    mode="leader-follower"
  fi

  result_dir="${RESULTS_BASE}/${config}"
  raw="${result_dir}/results_wr${label}_threads${THREADS}.csv"
  final="${result_dir}/${config}_results_wr${label}_threads${THREADS}.csv"

  mkdir -p "${result_dir}"
  log "START ${config} wr${label}% (${DURATION_SECONDS}s, ${THREADS} threads)"

  if RESULT_DIR="${result_dir}" \
    MODE="${mode}" \
    WRITE_RATIO="${ratio}" \
    THREADS="${THREADS}" \
    DURATION_SECONDS="${DURATION_SECONDS}" \
    KEY_SPACE="${KEY_SPACE}" \
    "${APP_DIR}/run-load-test.sh" &&
    mv "${raw}" "${final}"; then
    log "DONE  ${config} wr${label}% -> ${final}"
  else
    log "FAIL  ${config} wr${label}%"
  fi
}

log "=== remote-runner started ==="
for config in ${CONFIGS}; do
  log "--- ${config} ---"
  deploy_config "${config}"
  for ratio in ${RATIOS}; do
    run_test "${config}" "${ratio}"
  done
done
log "=== ALL DONE ==="
