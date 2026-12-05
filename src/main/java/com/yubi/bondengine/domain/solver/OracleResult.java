package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.model.Tier;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Combined outcome from {@link DualSolverOracle} including verdict, polished yield, and trace details.
 */
public record OracleResult(
        OracleVerdict verdict,
        BigDecimal yield,
        BigDecimal residual,
        Tier tier,
        SolveResult newton,
        SolveResult brent,
        BigDecimal yieldGap,
        boolean illConditioned,
        BigDecimal residualRaw) {

    public OracleResult {
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(yield, "yield");
        Objects.requireNonNull(residual, "residual");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(newton, "newton");
    }

    public OracleResult(
            OracleVerdict verdict,
            BigDecimal yield,
            BigDecimal residual,
            Tier tier,
            SolveResult newton,
            SolveResult brent,
            BigDecimal yieldGap,
            boolean illConditioned) {
        this(verdict, yield, residual, tier, newton, brent, yieldGap, illConditioned, residual);
    }
}
