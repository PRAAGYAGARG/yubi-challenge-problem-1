package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.calendar.BusinessDayAdjuster;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.HolidayCalendar;
import com.yubi.bondengine.domain.daycount.AccrualContext;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generates deterministic cash-flow schedules from validated term sheets (Section 6.4).
 */
public final class ScheduleGenerator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private ScheduleGenerator() {
    }

    public static Schedule generate(TermSheet termSheet, CalendarRegistry calendars) {
        ScheduleValidator.validate(termSheet);
        HolidayCalendar calendar = calendars.get(termSheet.calendarId());
        return generateValidated(termSheet, calendar);
    }

    public static Schedule generate(TermSheet termSheet, HolidayCalendar calendar) {
        ScheduleValidator.validate(termSheet);
        return generateValidated(termSheet, calendar);
    }

    private static Schedule generateValidated(TermSheet ts, HolidayCalendar calendar) {
        String tsHash = TermSheetHasher.hash(ts, calendar.versionHash());
        MathContext mc = NumericPolicy.DEFAULT_MATH_CONTEXT;

        if (ts.type() == InstrumentType.ZERO) {
            LocalDate payDate = BusinessDayAdjuster.adjust(
                    ts.maturityDate(), ts.businessDayConvention(), calendar);
            BigDecimal redemptionAmount = ts.faceValue()
                    .multiply(ts.redemptionPercent(), mc)
                    .divide(HUNDRED, mc);
            CouponPeriod single = new CouponPeriod(
                    1,
                    ts.issueDate(),
                    ts.maturityDate(),
                    payDate,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    ts.faceValue(),
                    BigDecimal.ZERO,
                    redemptionAmount,
                    redemptionAmount);
            return new Schedule(List.of(single), ts.faceValue(), tsHash);
        }

        Frequency freq = ts.couponFrequency();
        BoundaryResult boundaryResult = generateBoundaries(
                ts.issueDate(), ts.maturityDate(), freq, ts.endOfMonth(), ts.stubRule());
        List<LocalDate> boundaries = boundaryResult.boundaries();
        int periodCount = boundaries.size() - 1;
        if (periodCount > ScheduleValidator.MAX_PERIODS) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Schedule has " + periodCount + " periods, exceeding limit " + ScheduleValidator.MAX_PERIODS,
                    "termSheet.maturityDate");
        }

        Map<LocalDate, BigDecimal> amortByDate = indexAndValidateAmortization(ts, boundaries);
        List<CouponPeriod> periods = new ArrayList<>(periodCount);
        BigDecimal cumulativeAmortFraction = BigDecimal.ZERO;
        int monthsPerPeriod = freq.monthsPerPeriod();

        for (int i = 1; i <= periodCount; i++) {
            LocalDate accrualStart = boundaries.get(i - 1);
            LocalDate accrualEnd = boundaries.get(i);
            LocalDate paymentDate = BusinessDayAdjuster.adjust(
                    accrualEnd, ts.businessDayConvention(), calendar);

            AccrualContext ctx = buildAccrualContext(
                    i, periodCount, accrualStart, accrualEnd, freq, monthsPerPeriod,
                    boundaryResult.shortFirstStub(), boundaryResult.shortLastStub(), ts.endOfMonth());
            BigDecimal dcf = ts.dayCount().fraction(accrualStart, accrualEnd, ctx);
            BigDecimal rate = activeRate(ts.couponRates(), accrualStart);
            BigDecimal outstandingStart = ts.faceValue()
                    .multiply(BigDecimal.ONE.subtract(cumulativeAmortFraction, mc), mc);

            BigDecimal rawCoupon = outstandingStart.multiply(rate, mc).multiply(dcf, mc);
            BigDecimal couponAmount = ts.couponRounding().apply(rawCoupon);

            BigDecimal principalAmount;
            if (i < periodCount) {
                BigDecimal amortFrac = amortByDate.getOrDefault(accrualEnd, BigDecimal.ZERO);
                principalAmount = amortFrac.signum() == 0
                        ? BigDecimal.ZERO
                        : ts.faceValue().multiply(amortFrac, mc);
                cumulativeAmortFraction = cumulativeAmortFraction.add(amortFrac, mc);
            } else {
                principalAmount = outstandingStart
                        .multiply(ts.redemptionPercent(), mc)
                        .divide(HUNDRED, mc);
            }
            BigDecimal totalCashflow = couponAmount.add(principalAmount, mc);

            periods.add(new CouponPeriod(
                    i,
                    accrualStart,
                    accrualEnd,
                    paymentDate,
                    dcf,
                    rate,
                    outstandingStart,
                    couponAmount,
                    principalAmount,
                    totalCashflow));
        }

        return new Schedule(periods, ts.faceValue(), tsHash);
    }

    private static AccrualContext buildAccrualContext(
            int periodIndex,
            int periodCount,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            Frequency freq,
            int monthsPerPeriod,
            boolean shortFirstStub,
            boolean shortLastStub,
            boolean endOfMonth) {
        if (periodIndex == 1 && shortFirstStub) {
            LocalDate quasiStart = accrualEnd.minusMonths(monthsPerPeriod);
            if (endOfMonth && isEndOfMonth(accrualEnd)) {
                quasiStart = YearMonth.from(quasiStart).atEndOfMonth();
            }
            return AccrualContext.of(quasiStart, accrualEnd, freq);
        }
        if (periodIndex == periodCount && shortLastStub) {
            LocalDate quasiEnd = accrualStart.plusMonths(monthsPerPeriod);
            if (endOfMonth && isEndOfMonth(accrualStart)) {
                quasiEnd = YearMonth.from(quasiEnd).atEndOfMonth();
            }
            return AccrualContext.of(accrualStart, quasiEnd, freq);
        }
        return AccrualContext.of(accrualStart, accrualEnd, freq);
    }

    private static Map<LocalDate, BigDecimal> indexAndValidateAmortization(
            TermSheet ts, List<LocalDate> boundaries) {
        if (ts.amortization().isEmpty()) {
            return Map.of();
        }
        Set<LocalDate> validCouponEnds = new HashSet<>(boundaries.subList(1, boundaries.size() - 1));
        Map<LocalDate, BigDecimal> byDate = new HashMap<>();
        for (int i = 0; i < ts.amortization().size(); i++) {
            AmortStep step = ts.amortization().get(i);
            if (!validCouponEnds.contains(step.date())) {
                throw new DomainException(
                        ErrorCode.AMORTIZATION_DATE_MISMATCH,
                        "Amortization date " + step.date() + " does not match any coupon accrualEnd before maturity",
                        "termSheet.amortization[" + i + "].date");
            }
            byDate.put(step.date(), step.principalFraction());
        }
        return byDate;
    }

    private static BigDecimal activeRate(List<RateStep> rates, LocalDate accrualStart) {
        BigDecimal active = rates.get(0).rate();
        for (int i = 1; i < rates.size(); i++) {
            RateStep step = rates.get(i);
            if (!step.effectiveFrom().isAfter(accrualStart)) {
                active = step.rate();
            } else {
                break;
            }
        }
        return active;
    }

    private static BoundaryResult generateBoundaries(
            LocalDate issueDate,
            LocalDate maturityDate,
            Frequency freq,
            boolean endOfMonth,
            StubRule stubRule) {
        int months = freq.monthsPerPeriod();
        if (stubRule == StubRule.SHORT_LAST || stubRule == StubRule.LONG_LAST) {
            return generateForward(issueDate, maturityDate, months, endOfMonth, stubRule);
        }
        return generateBackward(issueDate, maturityDate, months, endOfMonth, stubRule);
    }

    private static BoundaryResult generateBackward(
            LocalDate issueDate,
            LocalDate maturityDate,
            int months,
            boolean endOfMonth,
            StubRule stubRule) {
        boolean maturityEom = endOfMonth && isEndOfMonth(maturityDate);
        List<LocalDate> reversed = new ArrayList<>();
        reversed.add(maturityDate);
        boolean shortFirst = false;

        for (int k = 1; ; k++) {
            if (k > ScheduleValidator.MAX_PERIODS + 2) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Schedule exceeds maximum allowed periods (" + ScheduleValidator.MAX_PERIODS + ")",
                        "termSheet.maturityDate");
            }
            LocalDate dk = maturityDate.minusMonths((long) k * months);
            if (maturityEom) {
                dk = YearMonth.from(dk).atEndOfMonth();
            }
            if (!dk.isAfter(issueDate)) {
                if (dk.equals(issueDate)) {
                    reversed.add(issueDate);
                } else if (stubRule == StubRule.NONE) {
                    throw new DomainException(
                            ErrorCode.SCHEDULE_IRREGULAR,
                            "maturityDate minus issueDate is not an integer multiple of "
                                    + months + "-month periods; set stubRule",
                            "termSheet.stubRule");
                } else if (stubRule == StubRule.SHORT_FIRST) {
                    reversed.add(issueDate);
                    shortFirst = true;
                } else {
                    // LONG_FIRST: drop d_(k-1) if k >= 2
                    if (k >= 2) {
                        reversed.remove(reversed.size() - 1);
                    }
                    reversed.add(issueDate);
                }
                break;
            }
            reversed.add(dk);
        }
        Collections.reverse(reversed);
        return new BoundaryResult(reversed, shortFirst, false);
    }

    private static BoundaryResult generateForward(
            LocalDate issueDate,
            LocalDate maturityDate,
            int months,
            boolean endOfMonth,
            StubRule stubRule) {
        boolean issueEom = endOfMonth && isEndOfMonth(issueDate);
        List<LocalDate> boundaries = new ArrayList<>();
        boundaries.add(issueDate);
        boolean shortLast = false;

        for (int j = 1; ; j++) {
            if (j > ScheduleValidator.MAX_PERIODS + 2) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Schedule exceeds maximum allowed periods (" + ScheduleValidator.MAX_PERIODS + ")",
                        "termSheet.maturityDate");
            }
            LocalDate ej = issueDate.plusMonths((long) j * months);
            if (issueEom) {
                ej = YearMonth.from(ej).atEndOfMonth();
            }
            if (!ej.isBefore(maturityDate)) {
                if (ej.equals(maturityDate)) {
                    boundaries.add(maturityDate);
                } else if (stubRule == StubRule.SHORT_LAST) {
                    boundaries.add(maturityDate);
                    shortLast = true;
                } else {
                    // LONG_LAST: drop e_(j-1) if j >= 2
                    if (j >= 2) {
                        boundaries.remove(boundaries.size() - 1);
                    }
                    boundaries.add(maturityDate);
                }
                break;
            }
            boundaries.add(ej);
        }
        return new BoundaryResult(boundaries, false, shortLast);
    }

    private static boolean isEndOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }

    private record BoundaryResult(
            List<LocalDate> boundaries,
            boolean shortFirstStub,
            boolean shortLastStub) {
    }
}
