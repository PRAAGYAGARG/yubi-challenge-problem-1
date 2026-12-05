**Submission Header:** Problem 1 - High-Precision Bond Pricing Engine  
**Candidate Name:** Praagya Garg  
**Institution & Roll Identifier:** VIT Vellore | 23BCT0016  
**GitHub Repository Link:** https://github.com/PRAAGYAGARG/yubi-challenge-problem-1  
**Target Commit Hash:** `79c06ac6eab2beb3155608ab217f8da9c5e2dbda` (code freeze; the submitted commit differs only in this line)

---

## 1. Problem Definition
Institutional bond desks require microsecond valuation paired with deterministic auditability. Standard floating-point calculators suffer cross-JVM drift, unstable JSON key ordering, silent yield solver failures, and mutable market-data lookups that break historical audits. ProofPrice guarantees deterministic pricing, cash-flow scheduling, analytic risk, demand elasticity, and byte-identical SHA-256 execution replay.

## 2. Solution Approach with usecase
Usecase: an institutional desk pricing `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING` bonds on any settlement date, inverting implied yields (`CLEAN_PRICE`/`DIRTY_PRICE`), valuing against Kafka curves (`CURVE`), estimating demand elasticity, and replaying historical quotes.
1. `FeedSimulator` streams monotonic market-data commits to Kafka -> `MarketDataService` persists immutable PostgreSQL snapshots.
2. Caller submits requests to `POST /v1/price` or `/v1/price/batch` (or CLI `make run`).
3. Engine normalises inputs, resolves cached schedules, values flows, runs the dual-solver oracle, hashes canonical trace (`SHA-256`), and persists/publishes results.
4. Auditor verifies bit-exact reproducibility via `POST /v1/replay` or `--replay-file`.
- **Trade-off & rationale:** Choosing a modular monolith (Java 21 / Spring Boot `3.5.16`) avoids microservice RPC serialization latency while ArchUnit enforces strict internal domain boundaries.

## 3. User Interface Design wherever applicable
Exposes a versioned REST API (`/v1/schedule`, `/v1/price`, `/v1/price/batch`, `/v1/traces/{inputHash}`, `/v1/replay`, `/v1/elasticity`, `/v1/market-data/snapshots/*`) with Swagger UI (`/swagger-ui.html`), RFC 9457 `ProblemDetail` errors, and `X-Engine-Version` headers. Offline verification runs via CLI (`EvalRunner`: `make run`, `--bond.eval.mode=input`, `--replay-file`), writing `eval-report.md`/`eval-report.json`/`benchmark.json`. No standalone SPA was added since consumers are automated trading/risk pipelines.

## 4. System Architecture & Technical Approach
Hexagonal layering (`domain`, `application`, `adapter`, `config`) isolates zero-dependency math inside `domain`, evaluating $P_{\text{dirty}} = \sum_{i=1}^k CF_i (1 + y/m)^{-m\tau_i}$ and $P_{\text{clean}} = P_{\text{dirty}} - AI$:
- **Dual Precision:** `EXACT` computes in `MathContext.DECIMAL128` (`BigDecimalMath`); `FAST` uses IEEE-754 `StrictMath` with `ExactPolisher` (`1e-12` yield tolerance).
- **Content-Addressed Replay:** Lexicographically sorted canonical JSON with stripped trailing zeroes drives `SHA-256` hashes stored in PostgreSQL (`V1__init.sql`). `ReplayVerifier` recomputes strictly from `requestCanonical`.
- **Dual-Solver Oracle:** Safeguarded `NewtonSolver` paired with `BrentSolver` (`ALWAYS`, `SAMPLED` 10%, `OFF`), logging `ERROR`/`WARN` + `oracle_event` rows on divergence/fallback.
- **Kafka & Elasticity:** `MarketDataConsumer` commits post-transaction offsets and fails closed to `market-data.events.dlq` on sequence gaps; `ElasticityEstimator` fits log-log OLS $\ln Q = \alpha + \varepsilon \ln P$ and yield elasticity $\varepsilon_y = -0.01 \cdot \varepsilon \cdot D_{\text{mod}} \cdot P$.

## 5. Invariants, Concurrency & Edge Conditions
All 22 invariants (`INV-01`–`INV-22`) pass across `88` Surefire tests (JUnit 5, jqwik `1,000`-try properties, ArchUnit) plus `3` Testcontainers integration suites. Targeted edges include leap years/Feb 29 (`DayCountVectorsTest`), EOM/short/long stubs (`ScheduleVectorsTest`), exact coupon-date and maturity settlement (`GoldenPricingTest`/`BOND_MATURED`), 1-day near-maturity ill-conditioning (`G8`), and unreachable yields (`PRICE_OUT_OF_RANGE`). Bounded `ExecutorService` + `Semaphore(4)` guarantee ordered `batchHash`; PIT kills `794/1,046` (`76%`) domain mutants (`100%` on `DualSolverOracle` comparisons).

## 6. Empirical Benchmarks & Performance Metrics
**Environment & baseline:** Docker `yubi-bond-engine:1.0.0 --bond.eval.mode=bench`, Linux `amd64`, AMD Ryzen 7 7445HS (12 vCPUs), OpenJDK `21.0.13.1`, `-XX:MaxRAMPercentage=75`, 20-flow USD fixed bond & seeded portfolio (`20261204`).
- **Eval:** `12` round-trips (`0.000e+00`), `G1`–`G8` golden vectors (`max err 0.000e+00`, `G1 = 94.6343616213`), `1,000` portfolio bonds (`0` failures), `1,019/1,019` replay `MATCH`, `5,000`-item batch parity, `20/20` `CURVE` replays, `E1`–`E2` (`4.800e-09` err); cold CI `make run` completes in `60 s` (`EvalRunner` `18.7 s` in `mvn verify` / `24.8 s` inside Docker `eval`).
- **Benchmarks:** `B1` (`EXACT` cached) `109.36 us` (`7,437/s`); `B2` (`FAST`) `19.90 us` (`36,547/s`, `max diff 8.63e-15`); `B3` (uncached) `167.41 us`; `B4` (`OFF`/`SAMPLED`/`ALWAYS`) `585.7`/`590.6`/`2,810.6 us`; `B5` (trace build) `+188.8 us`; `B6` (`100k` batch) `52.06 s` (1t) -> `15.32 s` (12t, `3.40x`, `6,561/s`); `B7` (`CURVE`) `392.47 us`; `B8` (`360-flow`) `782.60 us`. JaCoCo: `93.21%` overall / `97.22%` domain.

## 7. Trade-Off Analysis & Scalability Limits
Java 21 / Spring Boot `3.5.16` trades slightly higher base memory for deterministic `BigDecimal` math and transactional Postgres/Kafka reliability. Enforced caps reject `> 100`-year schedules, `> 10,000`-item HTTP batches, and `> 5 MB` bodies. Empirical `B6` profiling (`54,393 ms` cumulative GC pause, `1,163 MB` heap, `0.28` efficiency at 12 threads, run under in-memory `eval` without a live database) shows `PricingTrace` JSON tree allocation limits 10x CPU/memory scaling; with `DataSource` and Kafka enabled at production scale, synchronous trace writes and single-partition ingestion would add I/O limits. Remediation skips JSON DOM materialization when `includeTrace=false` (streaming SHA-256 directly), batches async trace writes, and shards Kafka feeds across partitions.

## 8. AI Assistance Audit Log (Mandatory)
Gemini assisted Java and Spring Boot scaffolding, verified through manual code reviews and automated suites. On the `100,000`-bond benchmark (`B6`), Gemini queued all `100,000` requests into a single in-memory batch call, retaining every `PricingTrace` JSON tree on the JVM heap simultaneously and crashing with `OutOfMemoryError`. Rather than raising heap limits, I enforced sequential `10,000`-item chunks in `BenchmarkRunner` so GC reclaims intermediate objects (`O(chunk)` peak memory). Five additional resolved incidents are logged in [`docs/AI_AUDIT_LOG.md`](docs/AI_AUDIT_LOG.md).
