#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPO_ROOT="$(cd "${API_DIR}/.." && pwd)"
SPEC_PATH="${1:-${API_DIR}/openapi.yaml}"

if [[ ! -f "${SPEC_PATH}" ]]; then
  echo "OpenAPI spec not found: ${SPEC_PATH}" >&2
  exit 1
fi

echo "Linting OpenAPI spec: ${SPEC_PATH}"

if command -v openapi-generator-cli >/dev/null 2>&1; then
  openapi-generator-cli validate -i "${SPEC_PATH}"
elif command -v docker >/dev/null 2>&1; then
  docker run --rm \
    -v "${REPO_ROOT}:/work" \
    openapitools/openapi-generator-cli:v7.19.0 \
    validate -i "/work/${SPEC_PATH#"${REPO_ROOT}/"}"
else
  echo "Neither openapi-generator-cli nor docker is available for lint validation." >&2
  exit 1
fi

python3 - <<'PY' "${SPEC_PATH}"
import pathlib
import re
import sys

spec = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
if "openapi: 3." not in spec:
    raise SystemExit("Lint failure: openapi version must be 3.x")
if re.search(r"^\s*paths:\s*$", spec, flags=re.M) is None:
    raise SystemExit("Lint failure: paths section is required")
if re.search(r"^\s*components:\s*$", spec, flags=re.M) is None:
    raise SystemExit("Lint failure: components section is required")
if re.search(r"example\\.com", spec, flags=re.I):
    print("Lint warning: example.com server URL is present; ensure runtime clients override base URL.")
PY

echo "OpenAPI lint checks passed."
