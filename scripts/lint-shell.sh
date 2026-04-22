#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${REPO_ROOT}"

SHELL_FILES=()
while IFS= read -r file; do
  SHELL_FILES+=("${file}")
done < <(git ls-files '*.sh' ':!:clients/generated-client/**')

if [[ "${#SHELL_FILES[@]}" -eq 0 ]]; then
  echo "No shell scripts found."
  exit 0
fi

for file in "${SHELL_FILES[@]}"; do
  bash -n "${file}"
done
echo "Shell syntax check passed."

if command -v shellcheck >/dev/null 2>&1; then
  shellcheck "${SHELL_FILES[@]}"
  echo "ShellCheck passed (local binary)."
  exit 0
fi

if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
  docker run --rm \
    -v "${REPO_ROOT}:/work" \
    -w /work \
    koalaman/shellcheck:stable \
    "${SHELL_FILES[@]}"
  echo "ShellCheck passed (docker)."
  exit 0
fi

echo "shellcheck is not installed and docker daemon is unavailable; cannot run shell lint." >&2
exit 1
