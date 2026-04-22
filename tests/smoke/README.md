# Compose Smoke Tests

This directory contains quick smoke checks for compose runtime modes.

## Covered Modes

- KV `leader-follower`
- KV `leaderless`

## Run

From repository root:

```bash
tests/smoke/run-compose-modes.sh
```

The script brings stacks up/down automatically and validates basic read/write behavior per mode.
