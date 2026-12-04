package com.yubi.bondengine.domain.pricing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * Pricing kernel abstraction for EXACT ({@code BigDecimal}) and FAST ({@code double}) evaluation (ADR-08, 13.4).
 */
public interface Kernel {

    Evaluation evaluate(Remaining remaining, BigDecimal yield, MathContext mc);

    record Evaluation(
            BigDecimal dirtyValue,
            BigDecimal dPdyRaw,
            BigDecimal d2Pdy2Raw,
            List<BigDecimal> discountFactors,
            List<BigDecimal> presentValues) {
    }
}
