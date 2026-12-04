package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;

/**
 * Outstanding principal at settlement, accrued interest, and clean/dirty conversion (Section 6.5).
 */
public final class Accrual {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Accrual() {
    }

    public static BigDecimal outstandingAtSettlement(TermSheet ts, LocalDate settlementDate, MathContext mc) {
        if (ts.amortization().isEmpty()) {
            return ts.faceValue();
        }
        BigDecimal paidFraction = BigDecimal.ZERO;
        for (AmortStep step : ts.amortization()) {
            if (!step.date().isAfter(settlementDate)) {
                paidFraction = paidFraction.add(step.principalFraction(), mc);
            }
        }
        return ts.faceValue().multiply(BigDecimal.ONE.subtract(paidFraction, mc), mc);
    }

    public static BigDecimal accruedInterestPer100(
            TermSheet ts,
            Remaining remaining,
            LocalDate settlementDate,
            BigDecimal outstandingAtSettlement,
            MathContext mc) {
        if (ts.type() == InstrumentType.ZERO) {
            return BigDecimal.ZERO;
        }
        CouponPeriod current = remaining.currentPeriod();
        if (settlementDate.equals(current.accrualStart())) {
            return BigDecimal.ZERO;
        }
        BigDecimal dcfAccrued = ts.dayCount().fraction(
                current.accrualStart(), settlementDate, remaining.currentPeriodContext());
        BigDecimal aiAmount = current.outstandingStart()
                .multiply(current.rate(), mc)
                .multiply(dcfAccrued, mc);
        return HUNDRED.multiply(aiAmount, mc).divide(outstandingAtSettlement, mc);
    }
}
