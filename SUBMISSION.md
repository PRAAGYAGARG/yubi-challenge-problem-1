Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Praagya Garg
Institution & Roll Identifier: VIT Vellore | 23BCT0016
GitHub Repository Link: https://github.com/PRAAGYAGARG/yubi-challenge-problem-1
Target Commit Hash: main (v1.0.0-submission tag)

# High-Precision Bond Pricing Engine — Submission Brief

## 1. Problem Definition
Institutional bond desks require microsecond-scale valuation coupled with audit-grade reproducibility. Standard floating-point calculators suffer cross-architecture drift, non-deterministic JSON ordering, opaque root-finder failures in yield-to-maturity (YTM) inversion, and mutable curve lookups that invalidate historical audits. ProofPrice delivers a deterministic pricing, schedule, risk, and demand-elasticity engine with verifiable SHA-256 execution traces.

## 2. Solution Approach with usecase
Usecase: an institutional Indian corporate & sovereign bond desk pricing `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING` instruments at settlement, solving implied yields (`CLEAN_PRICE`/`DIRTY_PRICE`), valuing against Kafka-streamed `INR-GSEC` curves with credit spreads (`CURVE`), estimating log-log price elasticity of demand (`POST /v1/elasticity`), and replaying past quotes months later bit-for-bit via `/v1/replay` or `--replay-file`.

## 3. User Interface Design
The primary operational interface is a versioned REST API (`/v1/schedule`, `/v1/price`, `/v1/price/batch`, `/v1/traces/{inputHash}`, `/v1/replay`, `/v1/elasticity`, `/v1/market-data/snapshots/*`) documented interactively via Swagger UI (`/swagger-ui.html`) with RFC 9457 `ProblemDetail` errors and `X-Engine-Version` headers. Offline verification exposes the `EvalRunner` CLI (`make run`, `--bond.eval.mode=input`, `--replay-file`), writing `eval-report.md`/`eval-report.json`/`benchmark.json`. No separate SPA was built because API consumers are automated trading/risk pipelines and CLI verifiers.

## 4. System Architecture and Technical Approach
A hexagonal modular monolith (`domain`, `application`, `adapter`, `config`) enforced by ArchUnit isolates zero-dependency math inside `domain`:
- **Dual Numeric Tiers (`NumericPolicy`):** `EXACT` uses `MathContext.DECIMAL128` (34 digits) via `BigDecimalMath`; `FAST` uses `StrictMath` double primitives polished on exit (`ExactPolisher`).
- **Feature A (Content-Addressed Trace & Replay):** Canonical JSON (`CanonicalJson`, sorted keys, stripped BigDecimal trailing zeroes) hashes inputs/outputs/traces (`SHA-256`), persisted idempotently in PostgreSQL (`Flyway V1__init.sql`). `ReplayVerifier` recomputes strictly from `requestCanonical`.
- **Feature B (Dual-Solver Oracle):** Safeguarded `NewtonSolver` paired with `BrentSolver` (`ALWAYS`, `SAMPLED` 10% by hash prefix, `OFF`), logging `ERROR`/`WARN` + writing `oracle_event` rows on `DIVERGED` or fallback.
- **Kafka Snapshots & Elasticity:** `MarketDataConsumer` commits offsets post-transaction; sequence gaps fail closed to `market-data.events.dlq`; results publish keyed by `inputHash` to `pricing.results`. `ElasticityEstimator` fits OLS $\ln Q = \alpha + \varepsilon \ln P$ and links yield elasticity $\varepsilon_y = -0.01 \cdot \varepsilon \cdot D_{\text{mod}} \cdot P$.

## 5. Invariants, Concurrency and Edge Conditions
All 22 specification invariants (`INV-01`–`INV-22`) are tested across unit tests, jqwik properties (`1,000` tries), ArchUnit rules, fuzzing (`MalformedInputFuzzTest`), and Testcontainers (`JdbcRepositoriesIT`, `KafkaMarketDataIT`, `EndToEndStackIT`). Bounded `ExecutorService` + chunked batching (`64` items) preserves deterministic input order and `batchHash` under concurrent batches guarded by a 4-permit `Semaphore`, a 5 MB request-body wrapper filter (`413`), and thread-safe Caffeine schedule caching (`50,000` max). PIT mutation testing kills `794/1,046` (`76%`) domain mutants and `23/23` (`100%`) comparison mutants in `DualSolverOracle`.

## 6. Empirical Benchmarks and Performance Metrics
Measured inside Docker (`bond-engine:local`, `--bond.eval.mode=bench`, Linux `amd64`, AMD Ryzen 7 7445HS, 12 vCPUs, OpenJDK `21.0.13.1`, `-XX:MaxRAMPercentage=75`):
- **Golden & Audit (`eval`):** `12` sample round-trips (`0.000e+00`), `G1`–`G8` golden vectors (`max err = 0.000e+00`, `G1 = 94.6343616213`), `1,000` random bonds (`0` invariant/oracle failures), `1,019/1,019` replay `MATCH`, `5,000`-item batch parity, `20/20` historical `CURVE` replays, `E1`–`E2` (`4.800e-09` err).
- **Throughput/Latency (`bench`):** `B1` (`EXACT` cached) `p50=109.36 us` (`7,437/s`); `B2` (`FAST`) `p50=19.90 us` (`36,547/s`, `max diff 8.63e-15`); `B3` (uncached) `p50=167.41 us` (`4,993/s`); `B4` (oracle `OFF`/`SAMPLED`/`ALWAYS`) `585.7`/`590.6`/`2,810.6 us`; `B5` (trace overhead) `+188.8 us`; `B6` (`100,000` mixed batch) `52.06 s` (1 thread) -> `15.32 s` (12 threads, `3.40x` speedup, `6,561/s`); `B7` (`CURVE` 11-pt) `p50=392.47 us`; `B8` (`360-flow`) `p50=782.60 us`.
- **Coverage & Container:** JaCoCo `93.21%` overall / `97.22%` domain; cold `eval` container passes in `33.3 s` (`~175 s` with cold Maven download).

## 7. Trade-Off Analysis and Scalability Limits
Following **ADR-02**, Java 21 + Spring Boot `3.5.16` was chosen over reactive/native frameworks for deterministic `BigDecimal` arithmetic, mature JDBC/Kafka transactional guarantees, and fast startup (`~3 s`) without GraalVM reflection complexity. Trading an in-process Caffeine cache for zero network hops assumes deterministic schedule recomputation across replicas. `EXACT` traces add `+188.8 us` serialization overhead cleanly avoided in `FAST`/`OFF` batch analytics. System caps enforce `100`-year schedules, piecewise-linear curve extrapolation, `10,000`-item HTTP batches, and `5 MB` request payloads.

## 8. AI Assistance Audit Log (Mandatory)
Gemini (specification authoring & implementation assistance) was used iteratively under mandatory ArchUnit, jqwik, PIT, and Docker verification gates. Four genuine AI-introduced defects—`FastKernel` double-scaling, safeguarded `NewtonSolver` false convergence, `InMemoryEventBus` Spring profile collision, and unanchored `.gitignore` masking `out` packages—plus post-audit ArchUnit clock detection in `DualSolverOracle` and 100k heap exhaustion in `BenchmarkRunner` were diagnosed, fixed, and verified via tests; details are logged in [`docs/AI_AUDIT_LOG.md`](docs/AI_AUDIT_LOG.md).
