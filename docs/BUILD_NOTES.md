# Build Notes

Records environment and specification resolution notes during implementation (Section 1.1).

- **P0 (2026-12-04):** Resolved all Maven versions and Docker digests per Section 12 (>= 14 days old as of 2026-12-04). Notably, `org.codehaus.mojo:extra-enforcer-rules` latest `1.13.0` was published 2026-11-22 (12 days old), so `1.12.1` (published 2026-09-11) was pinned instead to comply with the 14-day supply-chain policy.
- **P0 (2026-12-04):** Repository remote set to `https://github.com/PRAAGYAGARG/yubi-challenge-problem-1.git`, optional Kubernetes manifests omitted per user instruction.
- **P8 (2026-12-04):** Replaced `dependency:resolve-plugins` in `Dockerfile` build stage with `-Dmaven.artifact.threads=16 -DincludeScope=runtime dependency:resolve` so cold `--no-cache` Docker build + full `eval` container completes within the `< 180s` gate (`145.7s` cold build + `33.3s` eval = `179.0s` / `~30-33s` eval warm).
- **PDF Compliance Audit (2026-12-04):** Renamed `KafkaMarketDataConsumer` -> `MarketDataConsumer`, aligned `pricing.results` Kafka key (`inputHash`) and payload schema (`schemaVersion`, `settlementDate`, `mode`), added `solver_seconds` and `market_data_age_seconds` metrics + oracle `ERROR`/`WARN` alerts, enforced chunked 5 MB body limits, achieved `23/23` (`100%`) PIT kill rate on `DualSolverOracle`, upgraded `BenchmarkRunner` (`B1`–`B8` + env capture + 100k batch scaling), added `--replay-file` + golden/histogram tables in `EvalRunner`/`ReportWriter`, and aligned `README.md`/`SUBMISSION.md` to Sections 17.1 & 17.3.
