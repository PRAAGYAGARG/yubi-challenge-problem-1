package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StubRulesTest {

    private final CalendarRegistry calendars = CalendarRegistry.defaultRegistry();

    @Test
    void forwardShortLastAndLongLastStubs() {
        TermSheet shortLast = baseTermSheet("2025-01-15", "2026-09-01", StubRule.SHORT_LAST, DayCountConvention.ACT_ACT_ICMA);
        Schedule sShort = ScheduleGenerator.generate(shortLast, calendars);
        assertThat(sShort.periods()).hasSize(4);
        assertThat(sShort.periods().get(3).accrualStart()).isEqualTo(LocalDate.of(2026, 7, 15));
        assertThat(sShort.periods().get(3).accrualEnd()).isEqualTo(LocalDate.of(2026, 9, 1));

        TermSheet longLast = baseTermSheet("2025-01-15", "2026-09-01", StubRule.LONG_LAST, DayCountConvention.ACT_365F);
        Schedule sLong = ScheduleGenerator.generate(longLast, calendars);
        assertThat(sLong.periods()).hasSize(3);
        assertThat(sLong.periods().get(2).accrualStart()).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(sLong.periods().get(2).accrualEnd()).isEqualTo(LocalDate.of(2026, 9, 1));
    }

    @Test
    void icmaRejectsLongStubs() {
        TermSheet icmaLongFirst = baseTermSheet("2025-10-10", "2027-02-28", StubRule.LONG_FIRST, DayCountConvention.ACT_ACT_ICMA);
        assertThatThrownBy(() -> ScheduleGenerator.generate(icmaLongFirst, calendars))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.UNSUPPORTED_COMBINATION);

        TermSheet icmaLongLast = baseTermSheet("2025-10-10", "2027-02-28", StubRule.LONG_LAST, DayCountConvention.ACT_ACT_ICMA);
        assertThatThrownBy(() -> ScheduleGenerator.generate(icmaLongLast, calendars))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.UNSUPPORTED_COMBINATION);
    }

    @Test
    void validatesPeriodLimitAndAmortizationDateMismatch() {
        TermSheet tooMany = new TermSheet(
                "TOO-MANY", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2000, 1, 10), LocalDate.of(2100, 1, 15),
                Frequency.MONTHLY, List.of(new RateStep(LocalDate.of(2000, 1, 10), new BigDecimal("0.05"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.SHORT_FIRST, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        assertThatThrownBy(() -> ScheduleGenerator.generate(tooMany, calendars))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        TermSheet badAmort = new TermSheet(
                "BAD-AMORT", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL, List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(new AmortStep(LocalDate.of(2021, 1, 16), new BigDecimal("0.2"))),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        assertThatThrownBy(() -> ScheduleGenerator.generate(badAmort, calendars))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.AMORTIZATION_DATE_MISMATCH);
    }

    @Test
    void validatorRejectsInvalidTermSheetsAndHasherNormalisesDecimals() {
        LocalDate d0 = LocalDate.of(2024, 1, 31);
        LocalDate d1 = LocalDate.of(2026, 1, 31);
        List<RateStep> r = List.of(new RateStep(d0, new BigDecimal("0.05")));

        assertThatThrownBy(() -> ScheduleValidator.validate(null))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "BAD ID!", InstrumentType.FIXED, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "usd", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "USD", BigDecimal.ZERO, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(1001), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "USD", BigDecimal.TEN, d1, d0,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "USD", BigDecimal.TEN, d0, d0.plusYears(101),
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.ZERO, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, List.of(), DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.ZERO, "USD", BigDecimal.TEN, d0, d1,
                null, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.STEP_UP, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, List.of(new RateStep(d0, new BigDecimal("0.05")), new RateStep(d0, new BigDecimal("0.06"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.FIXED, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, List.of(new RateStep(d0.plusDays(1), new BigDecimal("0.05"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.AMORTIZING, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(new AmortStep(d1, new BigDecimal("0.5"))),
                BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> ScheduleValidator.validate(new TermSheet(
                "OK-1", InstrumentType.AMORTIZING, "USD", BigDecimal.TEN, d0, d1,
                Frequency.ANNUAL, r, DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(new AmortStep(d0.plusYears(1), new BigDecimal("0.6")),
                        new AmortStep(d0.plusMonths(6), new BigDecimal("0.5"))),
                BigDecimal.valueOf(100), CouponRounding.NONE)))
                .isInstanceOf(DomainException.class);

        TermSheet a = new TermSheet(
                "HASH-1", InstrumentType.FIXED, "USD", new BigDecimal("100.00"), d0, d1,
                Frequency.ANNUAL, List.of(new RateStep(d0, new BigDecimal("0.0500"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.SHORT_LAST, List.of(), new BigDecimal("100.0"), CouponRounding.NONE);
        TermSheet b = new TermSheet(
                "HASH-1", InstrumentType.FIXED, "USD", new BigDecimal("100"), d0, d1,
                Frequency.ANNUAL, List.of(new RateStep(d0, new BigDecimal("0.05"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.SHORT_LAST, List.of(), new BigDecimal("100"), CouponRounding.NONE);
        assertThat(TermSheetHasher.hash(a, "v1")).isEqualTo(TermSheetHasher.hash(b, "v1"));
        assertThat(ScheduleGenerator.generate(a, com.yubi.bondengine.domain.calendar.WeekendCalendar.INSTANCE)
                .periods()).hasSize(2);
    }

    private static TermSheet baseTermSheet(
            String issue, String maturity, StubRule stubRule, DayCountConvention dayCount) {
        return new TermSheet(
                "STUB-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.parse(issue), LocalDate.parse(maturity),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.parse(issue), new BigDecimal("0.05"))),
                dayCount, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, stubRule, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
    }
}
