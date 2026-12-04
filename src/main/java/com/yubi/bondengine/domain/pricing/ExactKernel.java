package com.yubi.bondengine.domain.pricing;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponPeriod;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/**
 * System-of-record {@code BigDecimal} pricing kernel using single fractional exponent factorisation (ADR-08, ADR-09).
 */
public final class ExactKernel implements Kernel {

    public static final ExactKernel INSTANCE = new ExactKernel();

    private ExactKernel() {
    }

    @Override
    public Evaluation evaluate(Remaining remaining, BigDecimal yield, MathContext mc) {
        int m = remaining.compoundingFrequency();
        BigDecimal mBd = BigDecimal.valueOf(m);
        BigDecimal onePlusYm = BigDecimal.ONE.add(yield.divide(mBd, mc), mc);
        if (onePlusYm.signum() <= 0) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Yield requires 1 + y/m > 0; got y=" + yield + ", m=" + m,
                    "pricing.yield");
        }

        BigDecimal v = BigDecimal.ONE.divide(onePlusYm, mc);
        BigDecimal w = remaining.w();
        BigDecimal df = w.signum() == 0 ? BigDecimal.ONE : BigDecimalMath.pow(v, w, mc);
        int offset = remaining.fullGridPeriodsOffset();
        for (int k = 0; k < offset; k++) {
            df = df.multiply(v, mc);
        }

        List<CouponPeriod> flows = remaining.flows();
        List<BigDecimal> taus = remaining.taus();
        int n = flows.size();
        List<BigDecimal> dfs = new ArrayList<>(n);
        List<BigDecimal> pvs = new ArrayList<>(n);

        BigDecimal dirtyValue = BigDecimal.ZERO;
        BigDecimal sumTauPv = BigDecimal.ZERO;
        BigDecimal sumTauTauPlus1Pv = BigDecimal.ZERO;

        for (int i = 0; i < n; i++) {
            BigDecimal cf = flows.get(i).totalCashflow();
            BigDecimal tau = taus.get(i);
            BigDecimal pv = cf.multiply(df, mc);
            dfs.add(df);
            pvs.add(pv);
            dirtyValue = dirtyValue.add(pv, mc);
            BigDecimal tauPv = tau.multiply(pv, mc);
            sumTauPv = sumTauPv.add(tauPv, mc);
            sumTauTauPlus1Pv = sumTauTauPlus1Pv.add(
                    tauPv.multiply(tau.add(BigDecimal.ONE, mc), mc), mc);
            if (i + 1 < n) {
                df = df.multiply(v, mc);
            }
        }

        BigDecimal vOverM = v.divide(mBd, mc);
        BigDecimal dPdyRaw = vOverM.negate().multiply(sumTauPv, mc);
        BigDecimal d2Pdy2Raw = vOverM.multiply(vOverM, mc).multiply(sumTauTauPlus1Pv, mc);
        return new Evaluation(dirtyValue, dPdyRaw, d2Pdy2Raw, List.copyOf(dfs), List.copyOf(pvs));
    }
}
