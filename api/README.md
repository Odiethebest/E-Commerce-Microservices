# API Contract Runbook

`api/openapi.yaml` is the single authoritative API contract source in this repository.

## Contract-First Workflow

1. Edit `api/openapi.yaml`.
2. Run lint gate:
   - `api/scripts/openapi-lint.sh`
3. Run backward-compat gate:
   - `api/scripts/check-openapi-backward-compat.sh`
4. Regenerate SDK:
   - `api/scripts/generate-sdk.sh`
5. If breaking changes are intentional, update baseline in the same change:
   - `api/scripts/update-openapi-baseline.sh`

## Notes

- `api/openapi.baseline.yaml` is only used by the backward-compat diff gate.
- `api/idl/` contains helper scripts and is non-authoritative for contract state.
