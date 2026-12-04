# Build Notes

Records environment and dependency resolution decisions during implementation.

- **2026-12-04:** Resolved all Maven versions and Docker digests under strict pinning (`>= 14 days` old as of `2026-12-04`). `org.codehaus.mojo:extra-enforcer-rules` `1.13.0` was published `2026-11-22`, so `1.12.1` (`2026-09-11`) was pinned to satisfy the supply-chain stability rule.
- **2026-12-04:** Repository remote set to `https://github.com/PRAAGYAGARG/yubi-challenge-problem-1.git`; optional Kubernetes manifests omitted per user choice.
- **2026-12-04:** Consolidated `Dockerfile` into a single `package` step with `-Dmaven.artifact.threads=5 -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.pool=false -Dmaven.wagon.rto=15000 -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.test.skip=true -Djacoco.skip=true`, removed redundant syntax image pull, and ensured `Makefile` `run`/`bench` pre-create writable `out/` before container launch so GitHub Actions `ubuntu-24.04` cold `make run` completes in `~60 s` (`<= 180 s`).
- **2026-12-04:** Standardized `MarketDataConsumer`, `pricing.results` schema (`inputHash` key, `schemaVersion`, `settlementDate`, `mode`, `oracleVerdict`), Micrometer `solver_seconds` & `market_data_age_seconds`, chunked `5 MB` HTTP request guard, `--replay-file` CLI flag, `100%` PIT kill rate on `DualSolverOracle` comparisons, and `B1`–`B8` benchmark suite.
