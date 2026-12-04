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

