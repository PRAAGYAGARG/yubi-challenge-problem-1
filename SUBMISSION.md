# Yubi Engineering Campus Challenge — Problem 1 Submission

- **Candidate Name:** Praagya Garg
- **GitHub Username:** `PRAAGYAGARG`
- **College Roll No.:** `23BCT0016`
- **College Name:** Vellore Institute of Technology, Vellore
- **Repository URL:** https://github.com/PRAAGYAGARG/yubi-challenge-problem-1
- **Release Tag:** `v1.0.0-submission`

---

## 1. Approach & Architecture

The solution implements a single modular monolith in Java 21 and Spring Boot `3.5.16` enforcing strict hexagonal boundaries verified statically by ArchUnit (`LayeringRulesTest`, `DeterminismRulesTest`). The `domain..` package has zero framework, Jackson, SQL, Kafka, clock, or unseeded randomness dependencies, isolating financial mathematics, schedule construction, solvers, hashing, snapshot transitions, and OLS analytics from Spring REST (`adapter.in.rest`), Kafka (`adapter.in.kafka`, `adapter.out.kafka`), PostgreSQL (`adapter.out.jdbc`), and CLI runners (`adapter.in.cli`). Deterministic batch concurrency splits ordered inputs into chunks processed across bounded workers and computes an order-preserving SHA-256 `batchHash`.

## 2. Precision, Conventions & Explicit Assumptions

- **Dual numeric tiers (`NumericPolicy`):** `EXACT` evaluates cash flows with `MathContext.DECIMAL128` (34 digits) and `BigDecimalMath.pow`/`exp`, rounding `HALF_EVEN` to 10 dp prices (`12` dp yields). `FAST` computes on IEEE-754 primitives via `StrictMath` and refines reported yields with `ExactPolisher` (`EXACT` tier).
- **Conventions:** All 6 day-count bases (`THIRTY_360_US`, `THIRTY_E_360`, `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `ACT_ACT_ICMA`), 4 BDCs (`UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING`), stubs (`NONE`, `SHORT_FIRST`, `LONG_FIRST`, `SHORT_LAST`, `LONG_LAST`), `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING` structures, plus piecewise-linear continuous zero-curve pricing with flat endpoint extrapolation.
- **Explicit assumptions:** Remaining cash flows require `accrualEnd > settlementDate`; yields satisfy $1 + y/m > 0$ within $[-0.5, 5.0]$; `ACT_ACT_ICMA` disallows long stubs (`UNSUPPORTED_COMBINATION`); coupon rounding defaults to `NONE`.

## 3. Determinism, Replay & Dual-Solver Verification

Canonical JSON serialization (`CanonicalJson`) sorts object keys lexicographically and normalises `BigDecimal` values with trailing zeroes stripped, driving `SHA-256` `inputHash`, `outputHash`, and `traceHash`. `ReplayVerifier` recomputes all stages strictly from `requestCanonical` and returns `MATCH`, `RESULT_DIVERGENCE`, `TRACE_DIVERGENCE`, `ENGINE_VERSION_MISMATCH`, or `STORED_RECORD_CORRUPT`.

YTM inversion runs safeguarded `NewtonSolver` paired with `BrentSolver` on the `EXACT` kernel (`DualSolverOracle`, modes `ALWAYS`, `SAMPLED` 10% by `inputHash[0..1]`, `OFF`), achieving `1,000/1,000` `AGREE` with `0` `DIVERGED` or `BOTH_FAILED` on the random portfolio audit and residual-based tolerance for near-maturity ill-conditioned cases (`G8`).

## 4. Market-Data Streaming, Snapshot Consistency & Resilience

`KafkaMarketDataConsumer` reads partitioned events (`market-data.events`, keyed by `feedId`) and commits offsets manually only after `@Transactional` PostgreSQL persistence (`JdbcMarketDataRepository` + `JdbcFeedCursorRepository`) succeeds. Sequence gaps (`seq != expectedNext`) fail closed, discard un-committed buffer events, and publish the batch with `SEQUENCE_GAP` headers to `market-data.events.dlq`. Malformed payloads retry 3 times (`500 ms` backoff) via `DefaultErrorHandler` before `DeadLetterPublishingRecoverer` routes them to DLQ. Pricing in `CURVE` mode resolves and permanently pins `(snapshotId, snapshotContentHash)` inside `pricing_trace`, preserving byte-identical replay after newer commits arrive.

## 5. Elasticity Analytics & Assumptions

`ElasticityEstimator` implements log-log OLS ($\ln Q = \alpha + \varepsilon \ln P$) for $\ge 3$ positive observations with distinct prices, reporting elasticity $\varepsilon$, standard error, t-statistic, $R^2$, demand classification (`ELASTIC`/`UNIT`/`INELASTIC`), sorted arc elasticities, demand projections, and optional bond yield elasticity ($\varepsilon_y \approx -0.01 \cdot \varepsilon \cdot D_{\text{mod}} \cdot P$). Sample fixtures `E1` (`-2.9999982549`) and `E2` (`-3.6158077600`) match reference values with max error `4.800e-09`.

## 6. Performance & Scalability Benchmarks

Measured in the `yubi-bond-engine:1.0.0` Docker container (`--bond.eval.mode=bench`, Java `21.0.13.1`, 12 vCPUs):
- **B1 (`EXACT` yield, 200k ops):** `p50=83.31 us`, `p95=157.98 us`, `p99=285.47 us`, `10,660 ops/s`
- **B2 (`FAST` yield, 200k ops):** `p50=12.73 us`, `p95=22.97 us`, `p99=57.79 us`, `62,720 ops/s`
- **B3 (`EXACT` price + oracle `ALWAYS`, 20k ops):** `p50=2,078.02 us`, `p99=5,439.20 us`, `441 ops/s`
- **B4 (`FAST` price + oracle `OFF`, 20k ops):** `p50=189.32 us`, `p99=559.50 us`, `4,464 ops/s`
- **B5 (`FAST` price + oracle `SAMPLED`, 20k ops):** `p50=203.60 us`, `p99=2,561.25 us`, `2,343 ops/s`
- **B6 (`CURVE` 20-flow, 200k ops):** `p50=149.76 us`, `p99=410.05 us`, `5,702 ops/s`
- **B7 (Batch `N=1000`, 10k items):** `p50=155.80 ms/batch`, `5,267 items/s`
- **B8 (`Replay` single, 20k ops):** `p50=563.76 us`, `p99=1,298.97 us`, `1,586 ops/s`

## 7. Testing, Invariants, Coverage & Mutation Evidence

- **Golden & sample accuracy:** `12` sample instruments (`max RT = 0.000e+00`) and `G1`–`G8` golden vectors (`max price err = 0.000e+00`, `G1 cleanPrice = 94.6343616213`, `rel risk = 0.000e+00`).
- **Random portfolio (`N=1,000`, seed `20261204`):** `0` invariant violations (`INV-03`..`INV-11`), `max RT = 5.000e-12`, `1,019/1,019` replay `MATCH`, and `5,000`-item sequential/batch hash parity.
- **Cold Docker `make run`:** Build `137.8 s` + eval `26.4 s` = `169.4 s` (`RESULT: PASS`, `< 180 s` gate).
- **Testcontainers IT & stack:** `JdbcRepositoriesIT`, `KafkaMarketDataIT`, `EndToEndStackIT`, and `make run-stack` (`verify-stack.sh`) all pass.
- **Mutation & coverage:** PIT `784/1,046` domain mutants killed (`75%`, test strength `77%`, `95%` mutated-line coverage); `mvn -B clean verify` JaCoCo line/branch gates satisfied.

## 8. AI Assistance Audit & Limitations

Every genuine AI-authored defect caught during development is logged in `docs/AI_AUDIT_LOG.md`, including double-scaling in `FastKernel`, premature safeguard convergence in `NewtonSolver`, `InMemoryEventBus` profile collision in Spring integration tests, and unanchored `out/` gitignore masking `adapter/out` packages. Limitations include `100`-year schedule horizon caps and default `NONE` coupon rounding.
