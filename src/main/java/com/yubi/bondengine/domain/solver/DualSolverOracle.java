package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.pricing.ExactKernel;
import com.yubi.bondengine.domain.pricing.Kernel;
import com.yubi.bondengine.domain.pricing.Remaining;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

/**
 * Self-verifying dual-solver oracle.
 */
public final class DualSolverOracle {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int TRACE_YIELD_SCALE = 17;

    private final YieldSolver primary;
    private final YieldSolver verifier;

    public DualSolverOracle() {
        this(new NewtonSolver(), new BrentSolver());
    }

    public DualSolverOracle(YieldSolver primary, YieldSolver verifier) {
        this.primary = Objects.requireNonNull(primary, "primary");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
    }

    public OracleOutcome solve(
            Remaining remaining,
            BigDecimal outstanding,
            BigDecimal targetDirtyPrice,
            BigDecimal initialGuess,
            NumericPolicy policy,
            OracleMode mode,
            String inputHashHex) {
        MathContext mc = policy.mathContext();
        validateBracket(remaining, outstanding, targetDirtyPrice, policy, mc);

        YieldSolver.SolverContext ctx = new YieldSolver.SolverContext(
                remaining, outstanding, targetDirtyPrice, initialGuess, policy);

        boolean runVerifier = switch (mode) {
            case ALWAYS -> true;
            case OFF -> false;
            case SAMPLED -> shouldSample(inputHashHex, policy.oracleSampleRate());
        };

        SolveResult newton = primary.solve(ctx);

        if (!runVerifier) {
            if (newton.converged()) {
                ExactPolisher.PolishOutcome polished = ExactPolisher.polishAndEvaluate(
                        remaining, outstanding, targetDirtyPrice, newton.root(), policy);
                OracleResult res = new OracleResult(
                        OracleVerdict.SKIPPED,
                        polished.reportedYield(),
                        polished.residual(),
                        policy.tier(),
                        newton,
                        null,
                        null,
                        false,
                        polished.residualRaw());
                return new OracleOutcome(res, polished.finalEvaluation());
            }
            SolveResult brentFallback = verifier.solve(ctx);
            if (!brentFallback.converged()) {
                throw new DomainException(
                        ErrorCode.SOLVER_FAILURE,
                        "Both primary Newton and fallback Brent solvers failed",
                        "pricing");
            }
            ExactPolisher.PolishOutcome polished = ExactPolisher.polishAndEvaluate(
                    remaining, outstanding, targetDirtyPrice, brentFallback.root(), policy);
            OracleResult res = new OracleResult(
                    OracleVerdict.NEWTON_FAILED_BRENT_USED,
                    polished.reportedYield(),
                    polished.residual(),
                    policy.tier(),
                    newton,
                    brentFallback,
                    null,
                    false,
                    polished.residualRaw());
            return new OracleOutcome(res, polished.finalEvaluation());
        }

        SolveResult brent = verifier.solve(ctx);
        if (!newton.converged() && !brent.converged()) {
            throw new DomainException(
                    ErrorCode.SOLVER_FAILURE,
                    "Both Newton and Brent solvers failed to converge",
                    "pricing");
        }
        if (!newton.converged()) {
            ExactPolisher.PolishOutcome polished = ExactPolisher.polishAndEvaluate(
                    remaining, outstanding, targetDirtyPrice, brent.root(), policy);
            OracleResult res = new OracleResult(
                    OracleVerdict.NEWTON_FAILED_BRENT_USED,
                    polished.reportedYield(),
                    polished.residual(),
                    policy.tier(),
                    newton,
                    brent,
                    null,
                    false,
                    polished.residualRaw());
            return new OracleOutcome(res, polished.finalEvaluation());
        }
        if (!brent.converged()) {
            throw new DomainException(
                    ErrorCode.SOLVER_FAILURE,
                    "Verifier Brent solver failed to converge",
                    "pricing");
        }

        BigDecimal yieldGap = newton.root().subtract(brent.root(), mc).abs()
                .setScale(TRACE_YIELD_SCALE, policy.rounding());
        boolean gapWithinTol = yieldGap.compareTo(policy.agreeYieldTol()) <= 0;

        boolean illConditioned = false;
        OracleVerdict verdict;
        BigDecimal candidate;
        if (gapWithinTol) {
            verdict = OracleVerdict.AGREE;
            candidate = newton.root();
        } else {
            BigDecimal resN = exactResidual(remaining, outstanding, targetDirtyPrice, newton.root(), mc).abs();
            BigDecimal resB = exactResidual(remaining, outstanding, targetDirtyPrice, brent.root(), mc).abs();
            if (resN.compareTo(policy.residualTol()) <= 0 && resB.compareTo(policy.residualTol()) <= 0) {
                verdict = OracleVerdict.AGREE;
                illConditioned = true;
                candidate = newton.root();
            } else {
                verdict = OracleVerdict.DIVERGED;
                candidate = brent.root();
            }
        }

        ExactPolisher.PolishOutcome polished = ExactPolisher.polishAndEvaluate(
                remaining, outstanding, targetDirtyPrice, candidate, policy);
        OracleResult res = new OracleResult(
                verdict,
                polished.reportedYield(),
                polished.residual(),
                policy.tier(),
                newton,
                brent,
                yieldGap,
                illConditioned,
                polished.residualRaw());
        return new OracleOutcome(res, polished.finalEvaluation());
    }

    private static void validateBracket(
            Remaining remaining,
            BigDecimal outstanding,
            BigDecimal targetDirty,
            NumericPolicy policy,
            MathContext mc) {
        BigDecimal pLo = exactDirtyPrice(remaining, outstanding, policy.yLo(), mc);
        BigDecimal pHi = exactDirtyPrice(remaining, outstanding, policy.yHi(), mc);
        if (pLo.compareTo(targetDirty) < 0 || pHi.compareTo(targetDirty) > 0) {
            throw new DomainException(
                    ErrorCode.PRICE_OUT_OF_RANGE,
                    "Target dirty price " + targetDirty + " outside bracket [" + pHi + ", " + pLo + "]",
                    "pricing");
        }
    }

    private static BigDecimal exactDirtyPrice(
            Remaining remaining, BigDecimal outstanding, BigDecimal yield, MathContext mc) {
        Kernel.Evaluation eval = ExactKernel.INSTANCE.evaluate(remaining, yield, mc);
        return HUNDRED.multiply(eval.dirtyValue(), mc).divide(outstanding, mc);
    }

    private static BigDecimal exactResidual(
            Remaining remaining, BigDecimal outstanding, BigDecimal targetDirty, BigDecimal yield, MathContext mc) {
        return exactDirtyPrice(remaining, outstanding, yield, mc).subtract(targetDirty, mc);
    }

    static boolean shouldSample(String inputHashHex, BigDecimal sampleRate) {
        if (inputHashHex == null || inputHashHex.length() < 2) {
            return true;
        }
        int firstByte = Integer.parseInt(inputHashHex.substring(0, 2), 16);
        double ratio = firstByte / 256.0;
        return ratio < sampleRate.doubleValue();
    }

    public record OracleOutcome(OracleResult oracleResult, Kernel.Evaluation evaluation) {
    }
}
