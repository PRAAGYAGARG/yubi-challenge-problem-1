**Submission Header:** Problem 1 - High-Precision Bond Pricing Engine  
**Candidate Name:** Praagya Garg  
**Institution & Roll Identifier:** VIT Vellore | 23BCT0016  
**GitHub Repository Link:** https://github.com/PRAAGYAGARG/yubi-challenge-problem-1  
**Target Commit Hash:** `2652441e368d5a1376a09b62f3624e27ab3ee5c0`

---

## 1. Problem Definition
Institutional bond desks require microsecond valuation paired with deterministic auditability. Standard floating-point calculators suffer cross-JVM drift, unstable JSON key ordering, silent yield solver failures, and mutable market-data lookups that break historical audits. ProofPrice guarantees deterministic pricing, cash-flow scheduling, analytic risk, demand elasticity, and byte-identical SHA-256 execution replay.

## 2. Solution Approach with usecase
- **Usecase:** An institutional fixed-income desk pricing `FIXED`, `ZERO`, `STEP_UP`, and `AMORTIZING` bonds on any settlement date, inverting implied yields (`CLEAN_PRICE`/`DIRTY_PRICE`), marking against Kafka-streamed curves (`CURVE`), estimating demand elasticity, and replaying quotes bit-for-bit months later.
- **Step-by-step user flow:** (1) `FeedSimulator` streams monotonic market-data commits to Kafka -> `MarketDataService` persists immutable PostgreSQL snapshots; (2) User posts to `POST /v1/price` or `/v1/price/batch` (or CLI `make run`); (3) Engine normalises inputs, resolves cached schedules, values flows, runs the dual-solver oracle, hashes canonical trace (`inputHash`, `outputHash`, `traceHash`), and persists/publishes results; (4) Auditor replays any quote via `POST /v1/replay` or `--replay-file`.
- **Decision trade-off & rationale:** Modular monolith (Java 21 / Spring Boot `3.5.16`) avoids RPC serialization latency and distributed transaction complexity while ArchUnit enforces microservice-clean internal domain boundaries.

## 3. User Interface Design wherever applicable
Exposes a versioned REST API (`/v1/schedule`, `/v1/price`, `/v1/price/batch`, `/v1/traces/{inputHash}`, `/v1/replay`, `/v1/elasticity`, `/v1/market-data/snapshots/*`) with interactive Swagger UI (`/swagger-ui.html`), RFC 9457 `ProblemDetail` responses, and `X-Engine-Version` headers. Offline verification runs via CLI (`EvalRunner`: `make run`, `--bond.eval.mode=input`, `--replay-file`), producing Markdown/JSON reports. No standalone frontend SPA was needed as primary consumers are trading/risk pipelines.

## 4. System Architecture & Technical Approach
Strict hexagonal layering (`domain`, `application`, `adapter`, `config`) verified by ArchUnit isolates zero-dependency math inside `domain`:
- **Dual Numeric Tiers (`NumericPolicy`):** `EXACT` uses `MathContext.DECIMAL128` (34 digits) via `BigDecimalMath`; `FAST` uses `StrictMath` IEEE-754 primitives polished via `ExactPolisher`.
- **Content-Addressed Replay:** Canonical JSON (`CanonicalJson`, sorted keys, stripped BigDecimal zeroes) drives `SHA-256` hashes stored idempotently in PostgreSQL (`V1__init.sql`). `ReplayVerifier` recomputes strictly from `requestCanonical`.
- **Dual-Solver Oracle:** Safeguarded `NewtonSolver` paired with `BrentSolver` (`ALWAYS`, `SAMPLED` 10%, `OFF`), logging `ERROR`/`WARN` and writing `oracle_event` rows on divergence/fallback.
- **Market Data & Elasticity:** `MarketDataConsumer` uses manual post-transaction acks with fail-closed `SEQUENCE_GAP` DLQ routing; `ElasticityEstimator` fits log-log OLS $\ln Q = \alpha + \varepsilon \ln P$ and links yield elasticity $\varepsilon_y = -0.01 \cdot \varepsilon \cdot D_{\text{mod}} \cdot P$.

## 5. Invariants, Concurrency & Edge Conditions
All 22 invariants (`INV-01`–`INV-22`) are verified via unit tests, jqwik properties (`1,000` tries), ArchUnit rules, malformed-input fuzzing, and Testcontainers (`JdbcRepositoriesIT`, `KafkaMarketDataIT`, `EndToEndStackIT`). Bounded `ExecutorService` + chunked batching (`64` items) guarantees input-ordered `batchHash` under concurrent calls, protected by a 4-permit `Semaphore`, 5 MB streaming body filter (`413`), and thread-safe Caffeine cache (`50,000` max). PIT kills `794/1,046` (`76%`) domain mutants and `23/23` (`100%`) `DualSolverOracle` comparison mutants.

## 6. Empirical Benchmarks & Performance Metrics
**Environment & baseline:** Docker container (`bond-engine:local --bond.eval.mode=bench`), Linux `amd64`, AMD Ryzen 7 7445HS (12 vCPUs), OpenJDK `21.0.13.1`, `-XX:MaxRAMPercentage=75`, canonical 20-flow USD fixed bond & seeded synthetic portfolio (`seed=20261204`).
- **Accuracy & Eval:** `12` sample round-trips (`0.000e+00`), `G1`–`G8` golden vectors (`max err = 0.000e+00`, `G1 = 94.6343616213`), `1,000` portfolio bonds (`0` invariant/oracle failures), `1,019/1,019` replay `MATCH`, `5,000`-item batch parity, `20/20` `CURVE` historical replays, `E1`–`E2` (`4.800e-09` err); cold `eval` passes in `33.3 s`.
- **Throughput & Latency:** `B1` (`EXACT` cached) `p50=109.36 us` (`7,437/s`); `B2` (`FAST`) `p50=19.90 us` (`36,547/s`, `max diff 8.63e-15`); `B3` (uncached) `p50=167.41 us` (`4,993/s`); `B4` (oracle `OFF`/`SAMPLED`/`ALWAYS`) `585.7`/`590.6`/`2,810.6 us`; `B5` (trace build) `+188.8 us`; `B6` (`100,000` batch) `52.06 s` (1t) -> `15.32 s` (12t, `3.40x` speedup, `6,561/s`); `B7` (`CURVE`) `392.47 us`; `B8` (`360-flow`) `782.60 us`.
- **Coverage:** JaCoCo `93.21%` overall / `97.22%` domain instructions.

## 7. Trade-Off Analysis & Scalability Limits
Per **ADR-02**, Java 21 / Spring Boot `3.5.16` prioritizes deterministic `BigDecimal` math and ACID PostgreSQL/Kafka guarantees over reactive/native frameworks. In-process Caffeine avoids network hops at the cost of node-local schedule warmup; `EXACT` traces add `+188.8 us` serialization overhead bypassed in `FAST`/`OFF` batch modes. Enforced caps reject schedules `> 100` years, batches `> 10,000` items, and HTTP bodies `> 5 MB`. At 10x scale, synchronous PostgreSQL `pricing_trace` writes and Kafka single-partition feed ordering become bottlenecks; remediation shards feeds across Kafka partitions, batches trace inserts asynchronously, and shards PostgreSQL by `inputHash` prefix.

## 8. AI Assistance Audit Log (Mandatory)
Gemini (specification authoring & implementation assistance) was used under continuous ArchUnit, jqwik, PIT, and Docker gates. Genuine AI-authored defects diagnosed and fixed—`FastKernel` double-scaling, safeguarded `NewtonSolver` false convergence, `InMemoryEventBus` Spring profile collision, unanchored `.gitignore` hiding `out` packages, `System.nanoTime()` ArchUnit leak in `DualSolverOracle`, and `B6` 100k heap exhaustion—are documented in [`docs/AI_AUDIT_LOG.md`](docs/AI_AUDIT_LOG.md).
