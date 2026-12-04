# AI Assistance Audit Log

Every genuine instance where an AI-assisted step produced flawed logic, an incorrect assumption, or a build/test issue is recorded here with its diagnosis and fix (Section 17.4). Fabrication is forbidden.

## Incident 1 — Double-scaling of `dirtyValue` in `FastKernel.evaluate` (Phase P2)

- **Date / Phase:** 2026-12-04, Phase P2
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** `FastKernel.evaluate(Remaining, BigDecimal, MathContext)` called `prepare(remaining, BigDecimal.ONE)`, which applied `scale = 100.0 / 1.0 = 100.0`, and returned the already-scaled price as `Evaluation.dirtyValue()`. `PricingEngine` then multiplied `eval.dirtyValue()` by `100 / outstandingAtSettlement` a second time.
- **How detected:** `KernelParityPropertyTest.fastAndExactKernelsAgreeWithin1e9AndMatchReferencePricer` (jqwik INV-09) failed immediately on the first run with an error of `9999.4416635957` instead of `<= 1e-9`.
- **Root cause:** Conflated the solver's per-100 `Prepared.evaluateDirtyPrice` scaling with the `Kernel.evaluate` contract (which specifies unscaled `dirtyValue` in currency units matching `ExactKernel`).
- **Fix:** Extracted `FastKernel.prepareWithScale(remaining, 1.0)` for `FastKernel.evaluate(...)` while retaining `scale = 100.0 / outstanding` in `FastKernel.prepare(...)` for the Newton solver. Verified with `KernelParityPropertyTest` (1,000 tries).

## Incident 2 — Safeguard bisection triggering false convergence in `NewtonSolver` (Phase P3)

- **Date / Phase:** 2026-12-04, Phase P3
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** In `NewtonSolver.solve`, when an out-of-range target pushed the Newton step outside `(yLo, yHi)`, the safeguard repeatedly bisected `yNext = (y + edge) * 0.5` toward `yLo`, shrinking `|yNext - y|` below `yTol` (`1e-12`), which triggered `SolveResult.success(yLo)` even though `|f(yLo)|` was non-zero (`> 900,000`).
- **How detected:** `NewtonSolverTest.convergesOnG1AndSafeguardsExtremeInitialGuesses` failed on the unreachable-target test (`1,000,000`) because `unreachable.converged()` returned `true` instead of `false`.
- **Root cause:** Checking `|yNext - y| <= yTol` on safeguarded bracket-bisection steps without distinguishing genuine Newton convergence from boundary clamping.
- **Fix:** Added a `safeguarded` guard so `|yNext - y| <= yTol` only declares convergence on un-clamped Newton steps (otherwise the next iteration evaluates `|f| <= priceTol` directly). Verified with `NewtonSolverTest` and `RoundTripPropertyTest` (1,000 tries).

## Incident 3 — Duplicate Spring bean binding between `InMemoryEventBus` and JDBC/Kafka adapters (Phase P7)

- **Date / Phase:** 2026-12-04, Phase P7
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** `ProfileConfig.inMemoryEventBus()` declared a concrete `InMemoryEventBus` bean guarded only by `@ConditionalOnMissingBean(InMemoryEventBus.class)`, without excluding `stack` and `integration` profiles.
- **How detected:** `JdbcRepositoriesIT` and `KafkaMarketDataIT` failed during `ApplicationContext` startup with `NoUniqueBeanDefinitionException` for `OracleEventRepository` (`jdbcOracleEventRepository` and `inMemoryEventBus`).
- **Root cause:** Although fallback adapters checked `@ConditionalOnMissingBean(OracleEventRepository.class)`, the underlying `InMemoryEventBus` instance already implemented `OracleEventRepository`, `ReplayAuditRepository`, and `ResultEventPublisher` and was instantiated unconditionally.
- **Fix:** Annotated `ProfileConfig.inMemoryEventBus()` with `@Profile("!stack & !integration")`, restricting the in-memory bus to standalone profiles. Verified by all 3 Testcontainers ITs passing.

## Incident 4 — Unanchored `.gitignore` pattern silently excluding `adapter/out/**` and `application/port/out/**` (Phase P7)

- **Date / Phase:** 2026-12-04, Phase P7
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** Phase P0 `.gitignore` contained `out/` instead of `/out/`, which matched nested `adapter/out/` and `application/port/out/` source directories.
- **How detected:** Running `git ls-files src/main/java/com/yubi/bondengine/adapter/out/` during the Phase P7 pre-commit audit returned zero tracked files.
- **Root cause:** Git treats ignore patterns without a leading slash as matching any path component at any depth, hiding Java packages literally named `out`.
- **Fix:** Anchored root directory patterns to `/target/` and `/out/` in `.gitignore` and committed all 20 previously hidden port, in-memory, JDBC, and Kafka source and test files.

## Incident 5 — `System.nanoTime()` clock leak inside `DualSolverOracle` (PDF Audit)

- **Date / Phase:** 2026-12-04, Full PDF Compliance Audit
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** Added `System.nanoTime()` calls inside `domain.solver.DualSolverOracle.solve(...)` while adding per-solver timing telemetry for the Micrometer `solver_seconds` timer.
- **How detected:** `DeterminismRulesTest.domain_must_not_use_clocks_or_randomness` (ArchUnit INV-22) failed on 6 `System.nanoTime()` call sites in `DualSolverOracle.java`.
- **Root cause:** Placed JVM monotonic timing instrumentation in a pure `domain` class instead of the `application` orchestration boundary.
- **Fix:** Removed clock calls and nanosecond fields from `DualSolverOracle` and `OracleResult`, and measured `PricingEngine.price` elapsed nanoseconds inside `PricingService.priceNormalised(...)` in the `application` layer.

## Incident 6 — Heap exhaustion on `B6` 100,000-item batch benchmark (PDF Audit)

- **Date / Phase:** 2026-12-04, Full PDF Compliance Audit
- **Tool / Model:** Gemini 4 Hydrogen (High)
- **What was generated:** `BenchmarkRunner.measureBatchScaling` passed all `100,000` `PricingRequest` items into a single `BatchPricingService.priceNormalisedBatch` call, retaining `100,000` full `PricingTrace` JSON trees and canonical strings simultaneously in `BatchOutcome`.
- **How detected:** Running `docker run ... --bond.eval.mode=bench` crashed during `B6` with `java.lang.OutOfMemoryError: Java heap space` under `-XX:MaxRAMPercentage=75`.
- **Root cause:** Exceeded the `10,000`-item per-batch design cap in a single heap-resident `BatchOutcome` list.
- **Fix:** Partitioned `B6`'s `100,000` mixed-instrument pass into sequential `10,000`-item `BatchPricingService` chunks so each batch releases intermediate traces before the next chunk runs.


