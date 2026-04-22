#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

cp "${API_DIR}/openapi.yaml" "${API_DIR}/openapi.baseline.yaml"
echo "Updated baseline: ${API_DIR}/openapi.baseline.yaml"
