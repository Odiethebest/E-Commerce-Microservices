#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
OLD_SPEC="${1:-${API_DIR}/openapi.baseline.yaml}"
NEW_SPEC="${2:-${API_DIR}/openapi.yaml}"

if [[ ! -f "${OLD_SPEC}" ]]; then
  echo "Baseline spec not found: ${OLD_SPEC}" >&2
  exit 1
fi
if [[ ! -f "${NEW_SPEC}" ]]; then
  echo "Current spec not found: ${NEW_SPEC}" >&2
  exit 1
fi

echo "Checking backward compatibility (basic endpoint diff gate)"
echo "Baseline: ${OLD_SPEC}"
echo "Current:  ${NEW_SPEC}"

python3 - <<'PY' "${OLD_SPEC}" "${NEW_SPEC}"
import pathlib
import re
import sys

http_methods = {"get", "post", "put", "patch", "delete", "head", "options", "trace"}

def parse_endpoints(path: str):
    lines = pathlib.Path(path).read_text(encoding="utf-8").splitlines()
    in_paths = False
    current_path = None
    endpoints = set()
    for line in lines:
        if re.match(r"^paths:\s*$", line):
            in_paths = True
            continue
        if not in_paths:
            continue
        if re.match(r"^[a-zA-Z0-9_-]+:\s*$", line):
            break

        path_match = re.match(r"^\s{2}(/[^:]+):\s*$", line)
        if path_match:
            current_path = path_match.group(1)
            continue

        method_match = re.match(r"^\s{4}([a-z]+):\s*$", line)
        if method_match and current_path:
            method = method_match.group(1).lower()
            if method in http_methods:
                endpoints.add((current_path, method))
    return endpoints

old_path, new_path = sys.argv[1], sys.argv[2]
old_eps = parse_endpoints(old_path)
new_eps = parse_endpoints(new_path)

removed = sorted(old_eps - new_eps)
if removed:
    print("Backward-compatibility gate failed: removed endpoints detected:")
    for p, m in removed:
        print(f"  - {m.upper()} {p}")
    print("If this is intentional, update api/openapi.baseline.yaml in the same change.")
    raise SystemExit(1)

print("Backward-compatibility gate passed: no endpoint removals detected.")
PY
