#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPO_ROOT="$(cd "${API_DIR}/.." && pwd)"
SPEC_PATH="${API_DIR}/openapi.yaml"
OUT_DIR="${REPO_ROOT}/clients/generated-client"

if [[ ! -f "${SPEC_PATH}" ]]; then
  echo "OpenAPI spec not found: ${SPEC_PATH}" >&2
  exit 1
fi

echo "Generating Java SDK from ${SPEC_PATH}"

if command -v openapi-generator-cli >/dev/null 2>&1; then
  openapi-generator-cli generate \
    -g java \
    -i "${SPEC_PATH}" \
    -o "${OUT_DIR}" \
    --additional-properties=invokerPackage=io.swagger.client,apiPackage=io.swagger.client.api,modelPackage=io.swagger.client.model,groupId=org.openapitools,artifactId=openapi-java-client,artifactVersion=1.0.0,dateLibrary=java8,library=native,serializationLibrary=jackson,hideGenerationTimestamp=true
elif command -v docker >/dev/null 2>&1; then
  docker run --rm \
    -u "$(id -u):$(id -g)" \
    -v "${REPO_ROOT}:/work" \
    openapitools/openapi-generator-cli:v7.19.0 generate \
    -g java \
    -i /work/api/openapi.yaml \
    -o /work/clients/generated-client \
    --additional-properties=invokerPackage=io.swagger.client,apiPackage=io.swagger.client.api,modelPackage=io.swagger.client.model,groupId=org.openapitools,artifactId=openapi-java-client,artifactVersion=1.0.0,dateLibrary=java8,library=native,serializationLibrary=jackson,hideGenerationTimestamp=true
else
  echo "Neither openapi-generator-cli nor docker is available for SDK generation." >&2
  exit 1
fi

cp "${SPEC_PATH}" "${OUT_DIR}/api/openapi.yaml"

# Keep the generated SDK Maven-only in this repository.
rm -rf \
  "${OUT_DIR}/.github" \
  "${OUT_DIR}/.travis.yml" \
  "${OUT_DIR}/build.gradle" \
  "${OUT_DIR}/build.sbt" \
  "${OUT_DIR}/settings.gradle" \
  "${OUT_DIR}/gradle.properties" \
  "${OUT_DIR}/gradle" \
  "${OUT_DIR}/gradlew" \
  "${OUT_DIR}/gradlew.bat" \
  "${OUT_DIR}/git_push.sh" \
  "${OUT_DIR}/.openapi-generator/FILES"

echo "SDK generation complete: ${OUT_DIR}"
