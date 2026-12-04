# High-Precision Fixed-Income Bond Pricing, Analytics & Replay Engine

A deterministic, bit-reproducible fixed-income pricing engine built with **Java 21** and **Spring Boot 3.5.16**, implementing exact `BigDecimal` (`MathContext.DECIMAL128`, 34 decimal digits) bond valuation, risk sensitivities, dual-solver YTM inversion (`Newton-Raphson` + `Brent-Dekker` oracle), canonical `SHA-256` replay verification, Kafka versioned market-data ingestion, and log-log demand elasticity estimation.

**Key Design Highlights**

- **Two-tier numerical core:** `EXACT` tier (`MathContext.DECIMAL128` + `BigDecimalMath.pow`/`exp`, rounded `HALF_EVEN` to 10 dp price / 12 dp yield) alongside a high-throughput `FAST` IEEE-754 `StrictMath` kernel with `ExactPolisher` refinement.
- **Independent dual-solver oracle:** Fast safeguarded `NewtonSolver` verified by `BrentSolver` on the `EXACT` kernel (`ALWAYS`, `SAMPLED` 10%, `OFF`), emitting `AGREE`, `NEWTON_FAILED_BRENT_USED`, `DIVERGED`, or `SKIPPED`.
- **Byte-identical determinism:** Canonical JSON (`CanonicalJson`) and `SHA-256` content addressing (`inputHash`, `outputHash`, `traceHash`), enforced statically with ArchUnit (`DeterminismRulesTest`, `LayeringRulesTest`).
- **Snapshot-pinned market data:** Monotonically sequenced Kafka events (`market-data.events`) committed atomically with PostgreSQL snapshots and cursors, manual post-commit acknowledgment, and fail-closed DLQ routing (`market-data.events.dlq`).

---

## 1. Prerequisites

| Dependency | Version / Minimum | Verification Command |
| --- | --- | --- |
| Docker Desktop / Engine | 24+ (with BuildKit & Compose v2) | `docker version` & `docker compose version` |
| GNU Make | 3.81+ (optional; Makefile wrappers) | `make --version` |
| JDK (optional local build) | Eclipse Temurin 21 LTS | `java -version` |
| Apache Maven (optional local build) | 3.9.9 | `mvn -version` |

No host Postgres or Kafka installation is required; both run inside Docker for local stack execution (`make run-stack`) and Testcontainers integration tests (`make test-integration`).

---

## 2. Quick Start — Self-Verifying Eval Container

Run the single-command containerised self-check from the repository root:

```bash
make run
```

This builds `yubi-bond-engine:1.0.0` (non-root UID `10001`), executes Steps 1–9 of `EvalRunner` against seed `20261204`, prints the Markdown evaluation summary ending with `RESULT: PASS`, and writes artifacts to `./out/`:

- `out/eval-report.md`
- `out/eval-report.json`
- `out/benchmark.json`

To price an arbitrary JSON request or batch file from disk via the same container:

```bash
docker run --rm -v "$(pwd)/src/main/resources/eval:/in:ro" yubi-bond-engine:1.0.0 \
  --bond.eval.mode=input --bond.eval.input=/in/bonds-sample.json
```

---

## 3. Quick Start — Full Stack (Postgres, Kafka & Feed Simulator)

```bash
make run-stack
```

`make run-stack` boots PostgreSQL 16 (Flyway V1 migrations), Apache Kafka 3.9.1 (KRaft), the Spring Boot `stack` service on `:8080`, and `feed-sim` (`SIM-FEED-1`, publishing 3 commits of 11 `INR-GSEC` curve tenors, 20 bond quotes, and 200 demand observations per commit), then runs [`scripts/verify-stack.sh`](file:///scripts/verify-stack.sh) to verify `/actuator/health`, Excel-parity G1 pricing (`94.6343616213`), `/v1/replay` (`MATCH`), and `SIM-FEED-1` latest snapshot ingestion before tearing down cleanly.

---

## 4. Architecture & Hexagonal Layout

```
src/main/java/com/yubi/bondengine/
├── domain/          Pure Java (zero Spring, Jackson, SQL, Kafka, clocks, or RNG)
│   ├── calendar/    WeekendCalendar, CsvHolidayCalendar, BusinessDayAdjuster
│   ├── daycount/    Thirty360Us, ThirtyE360, Act360, Act365Fixed, ActActIsda, ActActIcma
│   ├── elasticity/  ElasticityEstimator (log-log OLS, arc elasticity, yield link)
│   ├── error/       ErrorCode, DomainException
│   ├── marketdata/  ZeroCurve, CurveInterpolator, MarketDataSnapshot, SnapshotBuilder
│   ├── model/       TermSheet, PricingRequest, PricingResult, RiskMetrics, NumericPolicy
│   ├── pricing/     ExactKernel, FastKernel, Accrual, Remaining, CurvePricer, RiskCalculator
│   ├── schedule/    ScheduleGenerator, ScheduleValidator, TermSheetHasher
│   ├── solver/      NewtonSolver, BrentSolver, ExactPolisher, DualSolverOracle
│   └── trace/       CanonicalJson, CanonicalJsonParser, Sha256, TraceBuilder, ReplayVerifier
├── application/     PricingService, BatchPricingService, ReplayService, MarketDataService, ElasticityService
├── adapter/
│   ├── in/          rest/ (OpenAPI + ProblemDetails), kafka/ (Consumer + Codec), cli/ (Eval, FeedSim, Bench)
│   └── out/         jdbc/ (PostgreSQL repositories), kafka/ (Topics, Result/DLQ publishers), memory/
└── config/          ExecutorConfig, CacheConfig, ProfileConfig, KafkaConsumerConfig, MetricsConfig
```

![Figure 1 — Deployment Topology](docs/diagrams/figure1-deployment.svg)

![Figure 2 — Hexagonal Layers & ArchUnit Boundaries](docs/diagrams/figure2-hexagonal-layers.svg)

![Figure 3 — Pricing, Hashing & Replay Pipeline](docs/diagrams/figure3-pricing-replay-pipeline.svg)

---

## 5. Key Architectural Decisions (ADRs)

| ADR | Decision | Rationale |
| --- | --- | --- |
| **ADR-01** | Modular monolith in Java 21 + Spring Boot 3.5 | Eliminates network serialization variance across pricing, oracle, and replay |
| **ADR-02** | Strict hexagonal ports enforced by ArchUnit | Keeps `domain..` pure, deterministic, and portable across JVM and Spring profiles |
| **ADR-03** | Single-node Caffeine schedule cache (50k) | Immutable `TermSheetHasher` keys eliminate cache-invalidation hazards without Redis |
| **ADR-04** | Two-tier `EXACT` / `FAST` + `DualSolverOracle` | Pairs 34-digit precision with sub-200 us `FAST` inversion guarded by exact verification |
| **ADR-05** | Manual Kafka ack after `@Transactional` Postgres commit + DLQ | Prevents offset advancement before durability and isolates sequence gaps without blocking other feeds |
| **ADR-06** | Docker Compose stack (Kubernetes omitted) | Single-host reproducibility under `make run` and `make run-stack` without cluster overhead |

---

## 6. Financial Math, Conventions & Explicit Assumptions

- **Conventions implemented:** `THIRTY_360_US` (NASD/Excel basis 0), `THIRTY_E_360` (basis 4), `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `ACT_ACT_ICMA` (reference period required; long stubs rejected with `UNSUPPORTED_COMBINATION`), BDCs (`UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING`), stubs (`NONE`, `SHORT_FIRST`, `LONG_FIRST`, `SHORT_LAST`, `LONG_LAST`), `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING`.
- **Pricing formula (`Remaining` + `ExactKernel`):** Given compounding frequency $m$, fractional period $w = m \cdot \text{dcf}(\text{settlement}, \text{nextAccrualEnd})$, and discount factor $v = (1 + y/m)^{-1}$, dirty value sums $CF_i \cdot v^{\tau_i}$ over remaining cash flows with $\tau_i = w + i$, quoted clean/dirty per 100 outstanding face (`cleanPrice = dirtyPrice - accruedInterest`).
- **Explicit assumptions:**
  - **A-01:** Remaining periods require `accrualEnd > settlementDate` (even when `PRECEDING` BDC moves `paymentDate` backward onto `settlementDate`).
  - **A-02:** `ZERO` coupon bonds quote accrual on an implicit notional coupon grid matching compounding frequency (`SEMI_ANNUAL` default).
  - **A-03:** Yield domain is strictly $1 + y/m > 0$ bounded inside $[-0.5, 5.0]$.
  - **A-04:** `CouponRounding` defaults to `NONE` (`CURRENCY_HALF_EVEN` / `CURRENCY_HALF_UP` configurable).
  - **A-05:** `CURVE` mode uses piecewise-linear continuous zero interpolation with flat extrapolation at curve endpoints.
  - **A-06:** Log-log demand OLS ($\ln Q = \alpha + \varepsilon \ln P$) requires $\ge 3$ positive observations with distinct prices; link to bond yield uses analytical modified duration $\varepsilon_y \approx -0.01 \cdot \varepsilon \cdot D_{\text{mod}} \cdot P$.

---

## 7. Determinism, Canonical Hashing & Replay Verification

Every pricing request normalises defaults via [`RequestNormaliser`](file:///src/main/java/com/yubi/bondengine/application/RequestNormaliser.java), pins any curve snapshot to a concrete `(snapshotId, contentHash)`, and serialises sorted-key canonical JSON with normalised decimal strings (`JsonValue.normaliseDecimal`, stripping trailing zeroes).

- `inputHash` = `SHA-256(requestCanonical)`
- `outputHash` = `SHA-256(resultJson)`
- `traceHash` = `SHA-256(traceCanonical)`

`ReplayVerifier` recomputes all stages strictly from `requestCanonical` + embedded/stored snapshot parameters and classifies outcomes as `MATCH`, `RESULT_DIVERGENCE`, `TRACE_DIVERGENCE`, `ENGINE_VERSION_MISMATCH`, or `STORED_RECORD_CORRUPT`.

---

## 8. REST API & OpenAPI Summary

Interactive Swagger UI is exposed at `/swagger-ui.html` (OpenAPI JSON at `/v3/api-docs`). Errors conform to RFC 9457 `application/problem+json` with `code`, `field`, and HTTP statuses (`400`, `404`, `413`, `422`, `429`, `500`, `503`).

| Method & Path | Summary |
| --- | --- |
| `POST /v1/price` | Price a bond in `YIELD`, `CLEAN_PRICE`, `DIRTY_PRICE`, or `CURVE` mode |
| `POST /v1/batch/price` | Deterministic parallel chunked pricing up to 10,000 items with ordered `batchHash` |
| `POST /v1/schedule` | Generate deterministic coupon/amortization cash-flow schedule |
| `POST /v1/replay` | Recompute and verify stored (`inputHash`) or supplied canonical trace JSON |
| `POST /v1/elasticity` | Constant-elasticity OLS, arc elasticity, projections, and optional bond yield link |
| `GET /v1/market-data/snapshots/latest` | Fetch latest immutable snapshot metadata & curve/quote counts by `feedId` |

---

## 9. Streaming Market-Data Pipeline & Resilience

[`KafkaMarketDataConsumer`](file:///src/main/java/com/yubi/bondengine/adapter/in/kafka/KafkaMarketDataConsumer.java) consumes `market-data.events` partitioned by `feedId` with manual acknowledgment committed only after `@Transactional` PostgreSQL snapshot persistence succeeds. Gaps (`seq != expectedNext`) fail closed by clearing in-flight buffer state and publishing to `market-data.events.dlq` with `errorCode=SEQUENCE_GAP`. Malformed JSON records retry 3 attempts (`500 ms` backoff) via `DefaultErrorHandler` before `DeadLetterPublishingRecoverer` routes them to DLQ.

---

## 10. Configuration Reference

| Property | Default | Description |
| --- | --- | --- |
| `bond.pricing.chunk-size` | `64` | Parallel batch task slice size |
| `bond.pricing.max-batch-size` | `10000` | Maximum items accepted by `/v1/batch/price` |
| `bond.pricing.max-concurrent-batches` | `4` | Backpressure semaphore permits (`429 TOO_MANY_REQUESTS` when saturated) |
| `bond.oracle.default-mode` | `ALWAYS` | Default dual-solver mode (`ALWAYS`, `SAMPLED`, `OFF`) |
| `bond.oracle.sample-rate` | `0.10` | Hash-deterministic sample fraction for `SAMPLED` mode |
| `bond.cache.schedule.max-size` | `50000` | Bounded Caffeine schedule cache size |
| `bond.eval.seed` | `20261204` | Deterministic PRNG seed for `EvalRunner` & `FeedSimulator` |
| `bond.eval.mode` | `full` | CLI eval mode (`full`, `bench`, `input`) |

---

## 11. Benchmarks & Capacity Envelope

Measured inside the `yubi-bond-engine:1.0.0` Docker container (`--bond.eval.mode=bench`, Java `21.0.13.1`, 12 virtual CPUs, `out/benchmark.json`, run `2026-12-04T13:11:55Z`):

| Benchmark | Description | Ops | p50 (us) | p95 (us) | p99 (us) | Throughput (ops/s) | Heap (MB) | GC Pause (ms) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **B1** | `EXACT` tier yield-mode 20-flow | 200,000 | 83.31 | 157.98 | 285.47 | 10,660 | 201.1 | 258 |
| **B2** | `FAST` tier yield-mode 20-flow | 200,000 | 12.73 | 22.97 | 57.79 | 62,720 | 422.7 | 49 |
| **B3** | `EXACT` tier price + oracle `ALWAYS` | 20,000 | 2,078.02 | 3,054.33 | 5,439.20 | 441 | 287.4 | 442 |
| **B4** | `FAST` tier price + oracle `OFF` | 20,000 | 189.32 | 361.88 | 559.50 | 4,464 | 177.5 | 56 |
| **B5** | `FAST` tier price + oracle `SAMPLED` (10%) | 20,000 | 203.60 | 1,806.31 | 2,561.25 | 2,343 | 159.7 | 103 |
| **B6** | `CURVE` interpolated 20-flow | 200,000 | 149.76 | 270.29 | 410.05 | 5,702 | 231.5 | 513 |
| **B7** | Parallel batch (`N=1000`) | 10,000 | 155,800.48 | 206,399.11 | 206,399.11 | 5,267 | 345.0 | 176 |
| **B8** | Single-request replay verification | 20,000 | 563.76 | 953.06 | 1,298.97 | 1,586 | 1,520.8 | 67 |

---

## 12. Verification, Coverage, Property & Mutation Results

- **Unit, Property, ArchUnit & REST Suite (`mvn -B clean verify`):** `85` Surefire unit, golden (`G1`–`G8`), jqwik property (`1,000`-try round-trip, `1,000`-try kernel parity, `500`-try FD risk & schedule invariants), and ArchUnit layering/determinism tests pass (`0` failures/errors/skipped) with `93.2%` bundle line coverage (`3,941/4,229` lines across `183` classes) and `95%–100%` line / `82%–94%` branch coverage across every `domain.*` package.
- **Testcontainers Integration (`mvn -B -Pintegration verify`):** `JdbcRepositoriesIT`, `KafkaMarketDataIT`, and `EndToEndStackIT` execute against pinned `postgres:16-alpine` and `apache/kafka:3.9.1` containers (Flyway migration, idempotent trace/snapshot persistence, malformed/gap DLQ routing, and snapshot-pinned historical replay).
- **Mutation Testing (`mvn -B -ntp org.pitest:pitest-maven:mutationCoverage`):** `784/1,046` domain mutants killed (`75%` mutation coverage, `77%` test strength, `95%` mutated-line coverage across `com.yubi.bondengine.domain.*`).
- **Docker Cold-Cache Timing Gate:** `--no-cache` container build (`137.8 s`) + full 9-step `eval` execution (`26.4 s`) completed end-to-end in `169.4 s` (`<= 180 s` budget), reporting `RESULT: PASS`, `0` invariant violations across `1,000` random bonds, `max |y_solved - y_orig| = 5.000e-12`, `1,019/1,019` replay `MATCH`, and `5,000`-item batch hash parity.

---

## 13. Supply-Chain Pinning, Limitations & Links

All Maven artifacts, plugins, Docker digests, and GitHub Action commit SHAs satisfy the 14-day release-age rule as of `2026-12-04`.

- **Known limitations:** Local currency rounding (`CouponRounding`) defaults to `NONE`; schedule generation caps horizons at `100` years / `1,200` periods; `ACT_ACT_ICMA` forbids `LONG_FIRST`/`LONG_LAST` stubs explicitly.
- [SUBMISSION.md](file:///SUBMISSION.md) — Executive submission summary (`<= 800` words)
- [docs/BUILD_NOTES.md](file:///docs/BUILD_NOTES.md) — Build & environment resolution notes
- [docs/DEPENDENCIES.md](file:///docs/DEPENDENCIES.md) — Complete pinned dependency, Docker digest & Action SHA registry
- [docs/AI_AUDIT_LOG.md](file:///docs/AI_AUDIT_LOG.md) — Honest AI-assisted defect & resolution audit log
- [LICENSE](file:///LICENSE) — MIT License
