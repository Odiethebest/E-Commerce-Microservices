# KV Load Tester Runbook

`load-tester` is a maintained module for KV experiments.

## Build

```bash
mvn -q -pl clients/load-tester -am package
```

## Run (Local Defaults)

Defaults target local KV leader endpoint `http://localhost:8080`.

```bash
mvn -q -pl clients/load-tester -am exec:java -Dexec.args="--duration 60 --threads 32 --write-ratio 0.1"
```

Leader-follower example:

```bash
mvn -q -pl clients/load-tester -am exec:java -Dexec.args="--write-target http://localhost:8080 --read-targets http://localhost:8080,http://localhost:8081,http://localhost:8082 --write-ratio 0.5 --threads 32"
```

## Results Policy

- Keep reproducibility scripts in repo (`plot.py`).
- Keep only minimal sample outputs in `results/sample/`.
- Do not commit full experiment CSV/PNG batches.
