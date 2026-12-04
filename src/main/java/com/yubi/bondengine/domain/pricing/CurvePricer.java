package com.yubi.bondengine.domain.pricing;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.domain.daycount.AccrualContext;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.CurveInterpolator;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.CouponPeriod;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Curve-based continuous zero-rate discounting with optional parallel spread (Section 6.8).
 */
public final class CurvePricer {

    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);

    private CurvePricer() {
    }

    public static Kernel.Evaluation evaluate(
            Remaining remaining,
            LocalDate settlementDate,
            ZeroCurve curve,
            BigDecimal spreadBps,
            MathContext mc) {
        BigDecimal spread = (spreadBps == null ? BigDecimal.ZERO : spreadBps)
                .divide(TEN_THOUSAND, mc);
        List<CouponPeriod> flows = remaining.flows();
        List<BigDecimal> dfs = new ArrayList<>(flows.size());
        List<BigDecimal> pvs = new ArrayList<>(flows.size());
        BigDecimal dirtyValue = BigDecimal.ZERO;

        for (CouponPeriod flow : flows) {
            BigDecimal t = DayCountConvention.ACT_365F.fraction(
                    settlementDate, flow.accrualEnd(), AccrualContext.EMPTY);
            BigDecimal z = CurveInterpolator.interpolate(curve, t, mc);
            BigDecimal exponent = z.add(spread, mc).negate().multiply(t, mc);
            BigDecimal df = BigDecimalMath.exp(exponent, mc);
            BigDecimal pv = flow.totalCashflow().multiply(df, mc);
            dfs.add(df);
            pvs.add(pv);
            dirtyValue = dirtyValue.add(pv, mc);
        }

        return new Kernel.Evaluation(
                dirtyValue,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.copyOf(dfs),
                List.copyOf(pvs));
    }
}
