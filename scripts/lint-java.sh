#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${REPO_ROOT}"

JAVA_FILES=()
while IFS= read -r file; do
  JAVA_FILES+=("${file}")
done < <(git ls-files '*.java' ':!:clients/generated-client/**' ':!:docs/archive/**')

if [[ "${#JAVA_FILES[@]}" -eq 0 ]]; then
  echo "No Java files found."
  exit 0
fi

python3 - "${JAVA_FILES[@]}" <<'PY'
import pathlib
import re
import sys

errors = []
for file_arg in sys.argv[1:]:
    path = pathlib.Path(file_arg)
    if not path.exists():
        continue
    with path.open("r", encoding="utf-8") as fh:
        for lineno, line in enumerate(fh, start=1):
            raw = line.rstrip("\n")
            if "\t" in raw:
                errors.append(f"{path}:{lineno}: tab character found")
            if re.search(r"[ \t]+$", raw):
                errors.append(f"{path}:{lineno}: trailing whitespace found")

if errors:
    print("Java lint failed:")
    for err in errors:
        print(f"  - {err}")
    raise SystemExit(1)

print("Java lint passed (no tabs/trailing whitespace).")
PY
