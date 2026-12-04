package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.daycount.AccrualContext;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Extracts remaining cash flows, fractional period {@code w}, and exponents {@code tau_i} (Section 6.4 #6, 6.5).
 */
public record Remaining(
        int firstRemainingIndex,
        CouponPeriod currentPeriod,
        AccrualContext currentPeriodContext,
        BigDecimal w,
        int compoundingFrequency,
        int fullGridPeriodsOffset,
        List<CouponPeriod> flows,
        List<BigDecimal> taus) {

    public static Remaining compute(
            TermSheet ts,
            Schedule schedule,
            LocalDate settlementDate,
            Frequency compoundingFreq,
            MathContext mc) {
        if (settlementDate == null) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "settlementDate is required",
                    "settlementDate");
        }
        if (settlementDate.isBefore(ts.issueDate())) {
            throw new DomainException(
                    ErrorCode.SETTLEMENT_BEFORE_ISSUE,
                    "settlementDate " + settlementDate + " is before issueDate " + ts.issueDate(),
                    "settlementDate");
        }
        if (!settlementDate.isBefore(ts.maturityDate())) {
            throw new DomainException(
                    ErrorCode.BOND_MATURED,
                    "settlementDate " + settlementDate + " is on or after maturityDate " + ts.maturityDate(),
                    "settlementDate");
        }
        if (ts.type() != InstrumentType.ZERO && compoundingFreq != ts.couponFrequency()) {
            throw new DomainException(
                    ErrorCode.UNSUPPORTED_COMBINATION,
                    "compoundingFrequency must equal couponFrequency for coupon bonds",
                    "compoundingFrequency");
        }

        int m = compoundingFreq.periodsPerYear();
        if (ts.type() == InstrumentType.ZERO) {
            return computeZero(ts, schedule, settlementDate, compoundingFreq, m, mc);
        }

        List<CouponPeriod> allPeriods = schedule.periods();
        int firstIdx = -1;
        for (int i = 0; i < allPeriods.size(); i++) {
            if (allPeriods.get(i).accrualEnd().isAfter(settlementDate)) {
                firstIdx = i;
                break;
            }
        }
        if (firstIdx < 0) {
            throw new DomainException(ErrorCode.BOND_MATURED, "No remaining flows after " + settlementDate, "settlementDate");
        }

        List<CouponPeriod> remainingFlows = allPeriods.subList(firstIdx, allPeriods.size());
        CouponPeriod current = remainingFlows.get(0);
        AccrualContext ctx = currentPeriodContext(ts, allPeriods, firstIdx, compoundingFreq);
        BigDecimal dcfToEnd = ts.dayCount().fraction(settlementDate, current.accrualEnd(), ctx);
        BigDecimal w = BigDecimal.valueOf(m).multiply(dcfToEnd, mc);

        List<BigDecimal> taus = new ArrayList<>(remainingFlows.size());
        for (int i = 0; i < remainingFlows.size(); i++) {
            taus.add(w.add(BigDecimal.valueOf(i), mc));
        }
        return new Remaining(current.index(), current, ctx, w, m, 0, remainingFlows, taus);
    }

    private static Remaining computeZero(
            TermSheet ts,
            Schedule schedule,
            LocalDate settlementDate,
            Frequency compoundingFreq,
            int m,
            MathContext mc) {
        int months = compoundingFreq.monthsPerPeriod();
        boolean maturityEom = ts.endOfMonth() && isEndOfMonth(ts.maturityDate());

        LocalDate gridEnd = ts.maturityDate();
        int fullPeriodsAfterGridEnd = 0;
        for (int k = 1; ; k++) {
            LocalDate gridStart = ts.maturityDate().minusMonths((long) k * months);
            if (maturityEom) {
                gridStart = YearMonth.from(gridStart).atEndOfMonth();
            }
            if (!gridStart.isAfter(settlementDate)) {
                AccrualContext ctx = AccrualContext.of(gridStart, gridEnd, compoundingFreq);
                BigDecimal dcf = ts.dayCount().fraction(settlementDate, gridEnd, ctx);
                BigDecimal w = BigDecimal.valueOf(m).multiply(dcf, mc);
                BigDecimal tau = w.add(BigDecimal.valueOf(fullPeriodsAfterGridEnd), mc);
                CouponPeriod single = schedule.periods().get(0);
                return new Remaining(
                        1,
                        single,
                        ctx,
                        w,
                        m,
                        fullPeriodsAfterGridEnd,
                        schedule.periods(),
                        List.of(tau));
            }
            gridEnd = gridStart;
            fullPeriodsAfterGridEnd++;
        }
    }

    private static AccrualContext currentPeriodContext(
            TermSheet ts, List<CouponPeriod> allPeriods, int firstIdx, Frequency freq) {
        CouponPeriod current = allPeriods.get(firstIdx);
        int months = freq.monthsPerPeriod();
        if (firstIdx == 0 && ts.stubRule() == StubRule.SHORT_FIRST) {
            LocalDate expectedRegularStart = current.accrualEnd().minusMonths(months);
            if (ts.endOfMonth() && isEndOfMonth(current.accrualEnd())) {
                expectedRegularStart = YearMonth.from(expectedRegularStart).atEndOfMonth();
            }
            if (!current.accrualStart().equals(expectedRegularStart)) {
                return AccrualContext.of(expectedRegularStart, current.accrualEnd(), freq);
            }
        }
        if (firstIdx == allPeriods.size() - 1 && ts.stubRule() == StubRule.SHORT_LAST) {
            LocalDate expectedRegularEnd = current.accrualStart().plusMonths(months);
            if (ts.endOfMonth() && isEndOfMonth(current.accrualStart())) {
                expectedRegularEnd = YearMonth.from(expectedRegularEnd).atEndOfMonth();
            }
            if (!current.accrualEnd().equals(expectedRegularEnd)) {
                return AccrualContext.of(current.accrualStart(), expectedRegularEnd, freq);
            }
        }
        return AccrualContext.of(current.accrualStart(), current.accrualEnd(), freq);
    }

    private static boolean isEndOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }
}
