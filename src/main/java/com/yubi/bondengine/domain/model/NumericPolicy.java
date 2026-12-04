package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Numeric policy controlling precision, tolerances, rounding, and tier (Section 6.10).
 * Embedded in every normalised request and inputHash.
 */
public record NumericPolicy(
        int precision,
        RoundingMode rounding,
        int priceScale,
        int yieldScale,
        int riskScale,
        int dfScale,
        BigDecimal yLo,
        BigDecimal yHi,
        BigDecimal yieldTol,
        BigDecimal priceTol,
        BigDecimal brentXTol,
        BigDecimal agreeYieldTol,
        BigDecimal residualTol,
        BigDecimal oracleSampleRate,
        CouponRounding couponRounding,
        Tier tier) {

    public static final MathContext DEFAULT_MATH_CONTEXT = MathContext.DECIMAL128;

    public static final NumericPolicy DEFAULT = new NumericPolicy(
            34,
            RoundingMode.HALF_EVEN,
            10,
            12,
            10,
            16,
            new BigDecimal("-0.5"),
            new BigDecimal("10.0"),
            new BigDecimal("1e-12"),
            new BigDecimal("1e-12"),
            new BigDecimal("1e-13"),
            new BigDecimal("1e-9"),
            new BigDecimal("1e-8"),
            new BigDecimal("0.10"),
            CouponRounding.NONE,
            Tier.EXACT);

    public NumericPolicy {
        if (precision < 16 || precision > 100) {
            throw new IllegalArgumentException("precision must be in [16, 100]");
        }
        Objects.requireNonNull(rounding, "rounding");
        Objects.requireNonNull(yLo, "yLo");
        Objects.requireNonNull(yHi, "yHi");
        Objects.requireNonNull(yieldTol, "yieldTol");
        Objects.requireNonNull(priceTol, "priceTol");
        Objects.requireNonNull(brentXTol, "brentXTol");
        Objects.requireNonNull(agreeYieldTol, "agreeYieldTol");
        Objects.requireNonNull(residualTol, "residualTol");
        Objects.requireNonNull(oracleSampleRate, "oracleSampleRate");
        Objects.requireNonNull(couponRounding, "couponRounding");
        Objects.requireNonNull(tier, "tier");
    }

    public MathContext mathContext() {
        if (precision == 34 && rounding == RoundingMode.HALF_EVEN) {
            return DEFAULT_MATH_CONTEXT;
        }
        return new MathContext(precision, rounding);
    }

    public NumericPolicy withTier(Tier newTier) {
        return new NumericPolicy(
                precision, rounding, priceScale, yieldScale, riskScale, dfScale,
                yLo, yHi, yieldTol, priceTol, brentXTol, agreeYieldTol, residualTol,
                oracleSampleRate, couponRounding, newTier);
    }

    public NumericPolicy withCouponRounding(CouponRounding newRounding) {
        return new NumericPolicy(
                precision, rounding, priceScale, yieldScale, riskScale, dfScale,
                yLo, yHi, yieldTol, priceTol, brentXTol, agreeYieldTol, residualTol,
                oracleSampleRate, newRounding, tier);
    }
}
