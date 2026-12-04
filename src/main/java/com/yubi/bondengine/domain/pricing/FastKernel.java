package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponPeriod;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/**
 * High-speed {@code double} / {@code StrictMath} pricing kernel for solver iterations and FAST-tier requests (ADR-08, 11.4).
 */
public final class FastKernel implements Kernel {

    public static final FastKernel INSTANCE = new FastKernel();

    private FastKernel() {
    }

    @Override
    public Evaluation evaluate(Remaining remaining, BigDecimal yield, MathContext mc) {
        Prepared prepared = prepareWithScale(remaining, 1.0);
        double y = yield.doubleValue();
        FastResult res = prepared.evaluateDirtyPrice(y);
        if (!res.valid()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Yield requires 1 + y/m > 0; got y=" + yield + ", m=" + remaining.compoundingFrequency(),
                    "pricing.yield");
        }
        int n = remaining.flows().size();
        List<BigDecimal> dfs = new ArrayList<>(n);
        List<BigDecimal> pvs = new ArrayList<>(n);
        double v = 1.0 / (1.0 + y / remaining.compoundingFrequency());
        double df = StrictMath.pow(v, prepared.w);
        for (int k = 0; k < prepared.offset; k++) {
            df *= v;
        }
        for (int i = 0; i < n; i++) {
            BigDecimal dfBd = new BigDecimal(Double.toString(df));
            dfs.add(dfBd);
            pvs.add(new BigDecimal(Double.toString(prepared.cashflows[i] * df)));
            if (i + 1 < n) {
                df *= v;
            }
        }
        return new Evaluation(
                new BigDecimal(Double.toString(res.dirtyPrice())),
                new BigDecimal(Double.toString(res.dPdy())),
                new BigDecimal(Double.toString(res.d2Pdy2())),
                List.copyOf(dfs),
                List.copyOf(pvs));
    }

    public static Prepared prepare(Remaining remaining, BigDecimal outstandingAtSettlement) {
        return prepareWithScale(remaining, 100.0 / outstandingAtSettlement.doubleValue());
    }

    private static Prepared prepareWithScale(Remaining remaining, double scale) {
        List<CouponPeriod> flows = remaining.flows();
        int n = flows.size();
        double[] cfs = new double[n];
        for (int i = 0; i < n; i++) {
            cfs[i] = flows.get(i).totalCashflow().doubleValue();
        }
        return new Prepared(
                cfs,
                remaining.w().doubleValue(),
                remaining.fullGridPeriodsOffset(),
                remaining.compoundingFrequency(),
                scale);
    }

    /**
     * Zero-allocation primitive snapshot used inside solver loops (Section 11.4).
     */
    public static final class Prepared {
        private final double[] cashflows;
        private final double w;
        private final int offset;
        private final int m;
        private final double scaleToPer100;

        private Prepared(double[] cashflows, double w, int offset, int m, double scaleToPer100) {
            this.cashflows = cashflows;
            this.w = w;
            this.offset = offset;
            this.m = m;
            this.scaleToPer100 = scaleToPer100;
        }

        public FastResult evaluateDirtyPrice(double y) {
            double onePlusYm = 1.0 + y / m;
            if (!(onePlusYm > 0.0) || Double.isNaN(onePlusYm) || Double.isInfinite(onePlusYm)) {
                return FastResult.INVALID;
            }
            double v = 1.0 / onePlusYm;
            double df = w == 0.0 ? 1.0 : StrictMath.pow(v, w);
            for (int k = 0; k < offset; k++) {
                df *= v;
            }
            double dirtyValue = 0.0;
            double sumTauPv = 0.0;
            double sumTauTauPlus1Pv = 0.0;
            int n = cashflows.length;
            for (int i = 0; i < n; i++) {
                double pv = cashflows[i] * df;
                double tau = w + offset + i;
                dirtyValue += pv;
                double tauPv = tau * pv;
                sumTauPv += tauPv;
                sumTauTauPlus1Pv += tauPv * (tau + 1.0);
                df *= v;
            }
            double dirtyPrice = dirtyValue * scaleToPer100;
            double vOverM = v / m;
            double dPdy = -vOverM * sumTauPv * scaleToPer100;
            double d2Pdy2 = vOverM * vOverM * sumTauTauPlus1Pv * scaleToPer100;
            return new FastResult(true, dirtyPrice, dPdy, d2Pdy2);
        }
    }

    public record FastResult(boolean valid, double dirtyPrice, double dPdy, double d2Pdy2) {
        public static final FastResult INVALID = new FastResult(false, Double.NaN, Double.NaN, Double.NaN);
    }
}
