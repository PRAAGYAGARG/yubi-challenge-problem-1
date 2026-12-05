# ProofPrice — High-Precision Deterministic Bond Pricing Engine

[![CI](https://img.shields.io/badge/CI-GitHub_Actions-2088FF)](.github/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-21-orange)](Dockerfile)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-6DB33F)](pom.xml)
[![JaCoCo Instruction Coverage](https://img.shields.io/badge/Coverage_Overall-93.21%25-brightgreen)](pom.xml)
[![Domain Coverage](https://img.shields.io/badge/Coverage_Domain-97.22%25-brightgreen)](pom.xml)
[![PIT Mutation](https://img.shields.io/badge/PIT_Domain_Killed-76%25-brightgreen)](pom.xml)

Deterministic fixed-income valuation, risk analytics, cash-flow scheduling, immutable SHA-256 execution traces with byte-identical replay verification, self-verifying dual-solver YTM oracle, Kafka-backed immutable market-data snapshots, and log-log demand elasticity estimation.

---

## 1. Quick Start

**Prerequisite:** Docker Desktop / Docker Engine only (no local JDK or Maven required).

```bash
make run
```

Windows Command Prompt (`cmd.exe`):

```cmd
docker build -t yubi-bond-engine:1.0.0 . && docker run --rm -v "%cd%\out:/app/out" yubi-bond-engine:1.0.0
```

Windows PowerShell:

```powershell
docker build -t yubi-bond-engine:1.0.0 .; if ($?) { docker run --rm -v "${PWD}\out:/app/out" yubi-bond-engine:1.0.0 }
```

- **Expected duration:** `60 s` cold `make run` on GitHub Actions `ubuntu-24.04` (`<= 180 s` mandate); `18.7 s` `EvalRunner` in `mvn verify` / `24.8 s` inside Docker `eval`.
- **Expected final output line:** `RESULT: PASS` (artifacts written to `out/eval-report.md`, `out/eval-report.json`, and `out/benchmark.json`).

---

## 2. What the Report Shows

Running `make run` executes the 9-step deterministic verification pipeline in profile `eval` and outputs `out/eval-report.md` and `out/eval-report.json`:

1. **Sample Portfolio Round-Trip (12 instruments):** Forward `YIELD` pricing followed by `CLEAN_PRICE` inversion verifies round-trip yield recovery within `1e-10`.
2. **Golden Verification Table (`G1`–`G8`):** Validates exact price, accrued interest, Modified/Macaulay Duration, Convexity, DV01 (`G1`–`G6`), curve spread sensitivity (`G7`), and near-maturity ill-conditioned residual tolerance (`G8`).
3. **Random Portfolio Mathematical Invariants (`N = 1,000`, seed `20261204`):** Verifies zero violations across `INV-03`–`INV-08` and `INV-11`.
4. **Deterministic Replay Verification (`1,019` traces):** Recomputes every trace strictly from stored inputs and reports the Replay Outcome Histogram (`MATCH` / `MISMATCH` / `ENGINE_VERSION_MISMATCH`).
5. **Dual-Solver Oracle Audit (`1,000` inversions):** Reports the Oracle Verdict Histogram (`AGREE`, `NEWTON_FAILED_BRENT_USED`, `DIVERGED`, `BOTH_FAILED`, `SKIPPED`).
6. **Parallel Batch Parity (`N = 5,000`):** Verifies byte-identical `outputHash` per item and identical ordered `batchHash` between sequential execution and `BatchPricingService`.
7. **Market-Data Feed & Historical Replay (`20` `CURVE` requests):** Feeds synthetic market-data commits (`FeedSimulator` -> `MarketDataService`), commits a newer snapshot, and replays earlier commit-pinned `CURVE` traces (`MATCH`).
8. **Elasticity Estimator (`E1`–`E2`):** Verifies log-log OLS parameters and bond yield elasticity linkage within `1e-6` (`4.80e-09` measured).
9. **Microbenchmark Suite (`B1`–`B8`):** Records `mean`, `p50`, `p95`, `p99`, `max`, throughput, `StdDev`, `CV (%)`, heap usage, and GC pauses.

---

## 3. Architecture Overview

The service is structured as a strict hexagonal modular monolith (`domain`, `application`, `adapter`, `config`), enforced statically by ArchUnit (`LayeringRulesTest`, `DeterminismRulesTest`).

![Deployment Topology](docs/diagrams/figure1-deployment.png)

![Hexagonal Layer Architecture](docs/diagrams/figure2-hexagonal-layers.png)

![Deterministic Pricing and Replay Pipeline](docs/diagrams/figure3-pricing-replay-pipeline.png)

---

## 4. Features

- **Bond Structures & Conventions:** `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING` bonds; 6 day-count conventions (`THIRTY_360_US`, `THIRTY_E_360`, `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `ACT_ACT_ICMA`); 4 business-day conventions (`UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING`); CSV holiday calendars (`WEEKENDS`, `IN-SAMPLE`, `US-SAMPLE`) loaded at startup; stub rules (`NONE`, `SHORT_FIRST`, `LONG_FIRST`, `SHORT_LAST`, `LONG_LAST`); `HALF_EVEN` coupon rounding (`NONE`, `CENT`, `NEAREST_INT`).
- **Four Pricing Modes & Analytic Risk:** `YIELD`, `CLEAN_PRICE`, `DIRTY_PRICE`, and `CURVE` (piecewise-linear continuously compounded zero curve with flat extrapolation and parallel spread in bps), returning Modified Duration, Macaulay Duration, Convexity, and DV01 per 1 bp.
- **Dual Numeric Tiers (`NumericPolicy`):** `EXACT` (`MathContext.DECIMAL128`, 34 significant digits via `BigDecimalMath`) and `FAST` (IEEE-754 `StrictMath`), with `ExactPolisher` refining yields to `1e-12` tolerance.
- **Beyond the Spec — Feature A (Content-Addressed Traces & Replay):** Canonical JSON normalization (`CanonicalJson`, sorted keys, stripped BigDecimal trailing zeroes) produces deterministic SHA-256 `inputHash`, `outputHash`, and `traceHash` stored in PostgreSQL and verifiable via `/v1/replay` or `--replay-file`.
- **Beyond the Spec — Feature B (Self-Verifying Dual-Solver YTM Oracle):** Pairs safeguarded `NewtonSolver` with `BrentSolver` on `EXACT` evaluations (`ALWAYS`, `SAMPLED`, `OFF`), handling flat/near-maturity ill-conditioned cases and failing safe to Brent on primary divergence or non-convergence.
- **Streaming Market-Data & Demand Elasticity:** Manual-ack Kafka ingestion (`MarketDataConsumer`) with sequence-gap fail-closed DLQ routing and immutable snapshot pinning, plus log-log OLS demand elasticity estimator (`POST /v1/elasticity`) linked to bond Modified Duration.

---

## 5. API Quick Tour

Interactive Swagger UI is available in `stack` mode at `http://localhost:8080/swagger-ui.html`. Every HTTP response includes `X-Engine-Version: 1.0.0`, and errors follow RFC 9457 (`application/problem+json`).

**Single Bond Pricing (`POST /v1/price`):**

```bash
curl -s -X POST http://localhost:8080/v1/price \
  -H "Content-Type: application/json" \
  -d '{
    "termSheet": {
      "instrumentId": "EXCEL-PARITY-1", "type": "FIXED", "currency": "USD",
      "faceValue": "100", "issueDate": "2007-11-15", "maturityDate": "2017-11-15",
      "couponFrequency": "SEMI_ANNUAL",
      "couponRates": [{"effectiveFrom": "2007-11-15", "rate": "0.0575"}],
      "dayCount": "THIRTY_360_US", "businessDayConvention": "UNADJUSTED",
      "calendarId": "WEEKENDS", "stubRule": "NONE"
    },
    "settlementDate": "2008-02-15",
    "compoundingFrequency": 2,
    "pricing": {"mode": "YIELD", "yield": 0.065},
    "options": {"tier": "EXACT", "oracle": "ALWAYS", "includeTrace": true}
  }'
```

**Parallel Batch Pricing (`POST /v1/price/batch`):**
Each item omits `null` fields (`response` on failure, `error` on success), and `batchHash` is the SHA-256 hex digest over UTF-8 lines in input index order: `"{index}:{outputHash}\n"` for succeeded items and `"{index}:ERR:{errorCode}\n"` for failed items.

```bash
curl -s -X POST http://localhost:8080/v1/price/batch \
  -H "Content-Type: application/json" \
  -d '{"items": [ { "...same PriceRequest object as above..." } ]}'
```

**Deterministic Trace Replay (`POST /v1/replay` & `GET /v1/traces/{inputHash}`):**
`GET /v1/traces/{inputHash}` validates `inputHash` against `^[0-9a-f]{64}$` and serves immutable canonical trace bytes with `Cache-Control: public, max-age=31536000, immutable` and `ETag: "<traceHash>"` (supporting `If-None-Match` -> `304`), where `traceHash` is the SHA-256 hex digest of the exact UTF-8 response body bytes returned.

```bash
curl -s -X POST http://localhost:8080/v1/replay \
  -H "Content-Type: application/json" \
  -d '{"inputHash": "<sha256-input-hash>"}'
```

**Price Elasticity of Demand (`POST /v1/elasticity`):**

```bash
curl -s -X POST http://localhost:8080/v1/elasticity \
  -H "Content-Type: application/json" \
  -d '{
    "observations": [{"price": 90, "quantity": 1371742}, {"price": 94, "quantity": 1204129}, {"price": 98, "quantity": 1062482}],
    "projectionPrices": [92, 100],
    "synthetic": false
  }'
```

**Monitoring & Prometheus Alert Rule:**
Metrics are exposed on `GET /actuator/prometheus` (`oracle_verdict_total`, `oracle_runs_total`, `solver_iterations`, `solver_seconds`, `replay_mismatch_total`, `market_data_age_seconds`, `market_data_gap_total`, `trace_persist_failed_total`, `results_publish_failed_total`):

```yaml
- alert: BondOracleSolverDivergence
  expr: rate(oracle_verdict_total{verdict="DIVERGED"}[5m]) > 0
  for: 1m
  labels:
    severity: critical
```

---

## 6. Running the Full Stack

Launch PostgreSQL (`postgres:16-alpine`), Kafka KRaft (`apache/kafka:3.9.1`), the Spring Boot service, and the market-data simulator (`feed-sim`), verify `/actuator/health` and latest `SIM-FEED-1` snapshot, and tear down cleanly:

```bash
make run-stack
```

For interactive development without automatic teardown, run `make stack-up` (`docker compose up -d --build`) and stop with `make stack-down` (`docker compose down -v`).

---

## 7. Testing & Invariant Verification

```bash
make test              # Unit, property (jqwik), API, and ArchUnit suite + JaCoCo gates
make test-integration  # Testcontainers PostgreSQL + Kafka integration suite (-Pintegration)
make mutation          # PIT mutation testing over domain.. packages
```

Measured verification results:
- **Unit, Property & ArchUnit Suite (`mvn -B clean verify`):** `90` tests run across JUnit 5, jqwik, and ArchUnit (`0` failures, `0` skipped, separate from the `3` Testcontainers integration suites under `-Pintegration`); **JaCoCo** overall instruction coverage `93.21%` (branch `78.22%`), `domain` instruction coverage `97.22%` (branch `88.25%`).
- **PIT Mutation Testing:** `794 / 1,046` (`76%`) domain mutations killed (`96%` mutated line coverage); `DualSolverOracle` achieves `23 / 23` (`100%`) killed with zero surviving comparison mutants.

| Invariant | Description | Verified By |
|---|---|---|
| `INV-01` | Day-count positivity, unit-interval monotonicity, ICMA parity | `DayCountPropertyTest` |
| `INV-02` | Strictly increasing schedule dates, full coverage, stub alignment | `SchedulePropertyTest` |
| `INV-03` | `dirty >= clean >= 0`, `accrued >= 0`, kernel `EXACT`/`FAST` parity within `1e-9` | `KernelParityPropertyTest` |
| `INV-04` | Yield-from-price round-trip recovers `y` within `1e-10` across `1,000` cases | `RoundTripPropertyTest` |
| `INV-05` | Duration (`ModDur == MacDur / (1 + y/m)`), Convexity, DV01 match finite differences | `RiskFiniteDifferenceTest` |
| `INV-06` | `CURVE` pricing strictly monotone in parallel shift and matches Excel-equivalent grid | `CurvePricingTest` |
| `INV-07` | Independent closed-form Excel & golden vectors `G1`–`G8` within `1e-8` | `GoldenPricingTest` |
| `INV-08` | Committed `hashes.json` output hashes match across JVMs and locales | `GoldenPricingTest` |
| `INV-09` | Log-log OLS slope, intercept, $R^2$, t-stat, arc elasticity, yield linkage | `ElasticityEstimatorTest` |
| `INV-10` | Dual-solver oracle detects faulty Newton and recovers Brent; 100% PIT comparison kills | `OracleFaultInjectionTest` |
| `INV-11` | Repeating identical inputs under varied JVM locales preserves byte-identical hashes | `DeterminismTest` |
| `INV-12` | Canonical trace JSON fields match result scalar fields identically | `TraceConsistencyTest` |
| `INV-13` | `ReplayVerifier` detects mutated results, traces, versions, and corrupt rows | `ReplayVerifierTest` |
| `INV-14` | Parallel `BatchPricingService` equals sequential execution bit-for-bit (`batchHash`) | `ParallelEqualsSequentialTest` |
| `INV-15` | 32 concurrent callers executing mixed pricing exhibit zero corruption | `ConcurrencyStressTest` |
| `INV-16` | Snapshot commit advances immutable versioned state and computes `contentHash` | `SnapshotBuilderTest` |
| `INV-17` | Seeded `FeedSimulator` generates replayable monotonic multi-commit event streams | `FeedSimulatorTest` |
| `INV-18` | Kafka + PostgreSQL fail-closed DLQ routing, Flyway schema, E2E stack lifecycle | `KafkaMarketDataIT`, `JdbcRepositoriesIT`, `EndToEndStackIT` |
| `INV-19` | Every `ErrorCode` maps cleanly to RFC 9457 `ProblemDetail` + `X-Engine-Version` | `ErrorModelTest` |
| `INV-20` | Fuzzing and > 5 MB HTTP body guard fail safely with `400` / `413` `ProblemDetail` | `MalformedInputFuzzTest` |
| `INV-21` | `domain` has zero dependencies on Spring, Jackson, JDBC, Kafka, or adapters | `LayeringRulesTest` |
| `INV-22` | `domain` forbids wall clocks, `System.nanoTime()`, and unseeded randomness | `DeterminismRulesTest` |

---

## 8. Benchmarks

Measured inside Docker (`yubi-bond-engine:1.0.0 --bond.eval.mode=bench`, Linux `amd64`, **AMD Ryzen 7 7445HS**, `12` logical cores, OpenJDK `21.0.13.1+2-LTS`, flags `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError`, max heap `5100 MB`, cgroup CPU/mem `max`, `out/benchmark.json`):

| ID | Description | Ops | Mean (us) | p50 (us) | p95 (us) | p99 (us) | Max (us) | Throughput (ops/s) | StdDev | CV (%) | Heap (MB) | GC Pause (ms) |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `B1` | Yield price, `EXACT`, 20-flow, schedule cached | 80,000 | 134.27 | 109.36 | 221.97 | 390.32 | 10,476.85 | 7,437 | 218 | 2.93 | 214.3 | 179 |
| `B2` | Yield price, `FAST`, 20-flow (`max \|EXACT-FAST\| = 8.63e-15`) | 80,000 | 27.30 | 19.90 | 53.01 | 142.46 | 5,106.90 | 36,547 | 7,006 | 19.17 | 125.0 | 43 |
| `B3` | Yield price, `EXACT`, 20-flow, schedule cache disabled | 40,000 | 200.12 | 167.41 | 321.05 | 545.14 | 5,235.86 | 4,993 | 312 | 6.25 | 94.7 | 114 |
| `B4` | Yield solve (`ALWAYS`; `OFF`=585.7 us, `SAMPLED`=590.6 us) | 8,000 | 3,036.54 | 2,810.64 | 4,074.88 | 6,415.38 | 10,411.67 | 329 | 6 | 1.82 | 306.9 | 248 |
| `B5` | Trace build + SHA-256 (`off`=108.3 us, `on`=297.0 us, +188.8 us) | 20,000 | 343.93 | 297.03 | 568.37 | 853.33 | 5,042.69 | 2,906 | 131 | 4.52 | 427.1 | 64 |
| `B6` | Mixed batch (`N=100,000`, `threads=12`) | 300,000 | 15,315.3 ms | 15,384.8 ms | 15,384.8 ms | 15,384.8 ms | 16,579.4 ms | 6,561 | 563 | 8.58 | 1,163.4 | 54,393 |
| `B7` | Curve pricing, 20-flow, 11-point curve | 40,000 | 477.17 | 392.47 | 863.15 | 1,868.27 | 14,263.64 | 2,095 | 189 | 9.01 | 70.3 | 531 |
| `B8` | Monthly 30-year bond (360 flows), `EXACT` | 10,000 | 866.75 | 782.60 | 1,219.80 | 1,695.54 | 5,596.53 | 1,153 | 31 | 2.70 | 142.5 | 112 |

**`B6` Mixed Batch Thread Scaling (`N = 100,000`):**

| Threads | Mean (ms) | p50 (ms) | Throughput (ops/s) | Speedup | Efficiency | CV (%) |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 52,056.99 | 52,265.89 | 1,921 | 1.00x | 1.00 | 0.82 |
| 2 | 29,500.05 | 28,914.75 | 3,396 | 1.76x | 0.88 | 5.03 |
| 4 | 18,716.75 | 18,672.70 | 5,345 | 2.78x | 0.70 | 2.62 |
| 12 | 15,315.33 | 15,384.85 | 6,561 | 3.40x | 0.28 | 8.58 |

Re-run benchmarks locally with `make bench`.

---

## 9. Configuration

All application properties and defaults in [`application.yml`](src/main/resources/application.yml) and [`application-eval.yml`](src/main/resources/application-eval.yml):

| Property | Default | Description |
|---|---|---|
| `spring.profiles.active` | _(none)_ | Profile selector: `eval`, `stack`, `feed-sim`, `test`, `integration` |
| `bond.pricing.parallelism` | `availableProcessors` | Fixed thread pool size for batch execution |
| `bond.pricing.chunk-size` | `64` | Items per submitted parallel worker task |
| `bond.pricing.max-batch-size` | `10000` | Maximum items allowed per HTTP `/v1/price/batch` call |
| `bond.pricing.max-concurrent-batches` | `4` | Admission semaphore permits before HTTP `429` |
| `bond.pricing.batch-timeout` | `30s` | Per-batch execution timeout |
| `bond.oracle.default-mode` | `ALWAYS` | Dual-solver verification default (`ALWAYS`, `SAMPLED`, `OFF`) |
| `bond.oracle.sample-rate` | `0.10` | Sampling fraction when `oracle=SAMPLED` |
| `bond.cache.schedule.max-size` | `50000` | Maximum cached bond schedules in Caffeine |
| `bond.trace.persist` | `true` | Persist content-addressed traces in PostgreSQL |
| `bond.kafka.topics.market-data` | `market-data.events` | Inbound Kafka market-data topic |
| `bond.kafka.topics.dlq` | `market-data.events.dlq` | Dead-letter queue topic |
| `bond.kafka.topics.results` | `pricing.results` | Outbound pricing results topic (`key=inputHash`) |
| `bond.kafka.concurrency` | `3` | Kafka listener consumer thread concurrency |
| `bond.eval.mode` | `full` (`eval` profile) | CLI mode (`full`, `bench`, `input`) |
| `bond.eval.output-dir` | `/app/out` | Destination for `eval-report.md`, `eval-report.json`, `benchmark.json` |
| `bond.eval.seed` | `20261204` | Deterministic PRNG seed for portfolio & feed simulation |
| `bond.eval.input` | _(empty)_ | External pricing request JSON path when `bond.eval.mode=input` |
| `bond.eval.random-portfolio-size` | `1000` | Random portfolio size audited by `InvariantAudit` |
| `replay-file` | _(empty)_ | Trace JSON file path verified via `--replay-file <path>` |

---

## 10. Project Layout

```text
.
├── Dockerfile                   # Multi-stage maven:3.9.9 + eclipse-temurin:21-jre container
├── Makefile                     # run, test, test-integration, run-stack, bench, mutation, check
├── docker-compose.yml           # postgres:16-alpine, kafka:3.9.1 KRaft, app, feed-sim
├── pom.xml                      # Strict Enforcer, JaCoCo, PIT, ArchUnit, Surefire/Failsafe config
├── docs/
│   ├── BUILD_NOTES.md           # Dependency/version supply-chain decisions
│   ├── DEPENDENCIES.md          # Locked runtime dependencies and licenses
│   └── diagrams/                # Architecture diagrams (PNG)
├── scripts/                     # check-structure.sh, check-words.sh, verify-stack.sh
├── src/main/
│   ├── java/com/yubi/bondengine/
│   │   ├── domain/              # Pure math, schedules, solvers, traces, elasticity (0 Spring deps)
│   │   ├── application/         # Orchestration services & hexagonal output ports
│   │   ├── adapter/in/          # REST controllers, Kafka MarketDataConsumer, EvalRunner & CLI
│   │   ├── adapter/out/         # JDBC repositories, Kafka producers, in-memory fallback bus
│   │   └── config/              # Thread pool, Caffeine cache, Micrometer, OpenAPI, Kafka error config
│   └── resources/               # YAML profiles, Flyway V1__init.sql, bundled calendars & fixtures
└── tests/                       # Unit, jqwik property, ArchUnit, REST MockMvc, & Testcontainers ITs
```

---

## 11. Design Decisions & Known Limitations

| Area | Decision | Rationale |
|---|---|---|
| Structure | Hexagonal modular monolith | Clean domain isolation verified by ArchUnit without RPC serialization overhead |
| Stack | Java 21 + Spring Boot 3.5 | Mature JDBC/Kafka/Prometheus/OpenAPI ecosystem with strong `BigDecimal` library support |
| Precision | `BigDecimal` `DECIMAL128` + IEEE-754 dual tiers | Deterministic cross-JVM exactness (`EXACT`) alongside 5.5x faster `FAST` analytics |
| Oracle | Safeguarded Newton + Brent dual-solver oracle | Fast quadratic convergence with guaranteed bracketed fallback and divergence alerts |
| Auditability | Content-addressed SHA-256 JSON traces | Immutable bit-exact auditability and deterministic historical replay |
| Streaming | Manual-ack Kafka + PostgreSQL transactional snapshots | Atomic cursor advancement and fail-closed sequence-gap DLQ isolation |

**Known Limitations:**
- Floating-rate notes, callable/putable options, inflation-linked cash flows, and tax/transaction-cost adjustments are out of scope (`UNSUPPORTED_COMBINATION`).
- Bond schedules exceeding 100 years / 1,200 periods are rejected cleanly (`UNSUPPORTED_COMBINATION`).
- Holiday calendars are static CSV files bundled in resources rather than live external holiday feeds.
- Zero curves use piecewise-linear continuous compounding with flat endpoint extrapolation (cubic spline / DNS not implemented).
- HTTP payloads above 5 MB (`GlobalExceptionHandler.RequestGuardFilter`) and batches above 10,000 items are rejected (`413` / `400`).
- Local in-process Caffeine schedule cache assumes single-instance deployment or deterministic schedule recomputation across nodes.

---

## 12. Supplying Out-of-Sample Data & CLI Replay

Evaluate external JSON pricing requests or batches directly inside the container:

```bash
docker run --rm -v "${PWD}/data:/data" yubi-bond-engine:1.0.0 \
  --bond.eval.mode=input --bond.eval.input=/data/my-bonds.json
```

Verify a saved trace JSON file from disk (exits `0` on `MATCH`, `1` on `MISMATCH`):

```bash
docker run --rm -v "${PWD}/data:/data" yubi-bond-engine:1.0.0 \
  --replay-file /data/trace.json
```

---

## 13. License & Security Note

Licensed under the MIT License ([`LICENSE`](LICENSE)). Docker Compose configuration (`postgres`/`bond` password `bond`) uses throwaway credentials strictly for local container verification and is never intended for production deployment.
