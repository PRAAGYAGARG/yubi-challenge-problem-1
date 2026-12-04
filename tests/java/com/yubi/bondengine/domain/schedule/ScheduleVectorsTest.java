package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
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

class ScheduleVectorsTest {

    private final CalendarRegistry calendars = CalendarRegistry.defaultRegistry();

    @Test
    void eomAndShortLongFirstStubVectorsMatchSpec() {
        Schedule s1 = ScheduleGenerator.generate(fixedBond(
                "2025-08-31", "2027-02-28", Frequency.SEMI_ANNUAL, true, StubRule.NONE), calendars);
        assertBoundaries(s1, "2025-08-31", "2026-02-28", "2026-08-31", "2027-02-28");

        Schedule s2 = ScheduleGenerator.generate(fixedBond(
                "2025-08-28", "2027-02-28", Frequency.SEMI_ANNUAL, false, StubRule.NONE), calendars);
        assertBoundaries(s2, "2025-08-28", "2026-02-28", "2026-08-28", "2027-02-28");

        Schedule s3 = ScheduleGenerator.generate(fixedBond(
                "2025-10-10", "2027-02-28", Frequency.SEMI_ANNUAL, false, StubRule.SHORT_FIRST), calendars);
        assertBoundaries(s3, "2025-10-10", "2026-02-28", "2026-08-28", "2027-02-28");

        assertThatThrownBy(() -> ScheduleGenerator.generate(fixedBond(
                "2025-10-10", "2027-02-28", Frequency.SEMI_ANNUAL, false, StubRule.NONE), calendars))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.SCHEDULE_IRREGULAR);

        Schedule s4 = ScheduleGenerator.generate(fixedBond(
                "2025-10-10", "2027-02-28", Frequency.SEMI_ANNUAL, false, StubRule.LONG_FIRST), calendars);
        assertBoundaries(s4, "2025-10-10", "2026-08-28", "2027-02-28");
    }

    @Test
    void amortizingStepUpAndZeroSchedulesMatchSpec() {
        TermSheet amort = new TermSheet(
                "AMORT-G5", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.09"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(
                        new AmortStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.4")),
                        new AmortStep(LocalDate.of(2022, 1, 15), new BigDecimal("0.3"))),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule amortSched = ScheduleGenerator.generate(amort, calendars);
        assertThat(amortSched.periods()).hasSize(3);
        assertThat(amortSched.periods().get(0).couponAmount()).isEqualByComparingTo("9");
        assertThat(amortSched.periods().get(1).couponAmount()).isEqualByComparingTo("5.4");
        assertThat(amortSched.periods().get(2).couponAmount()).isEqualByComparingTo("2.7");
        assertThat(amortSched.periods().get(0).principalAmount()).isEqualByComparingTo("40");
        assertThat(amortSched.periods().get(1).principalAmount()).isEqualByComparingTo("30");
        assertThat(amortSched.periods().get(2).principalAmount()).isEqualByComparingTo("30");

        TermSheet stepUp = new TermSheet(
                "STEP-G6", InstrumentType.STEP_UP, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(
                        new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.06")),
                        new RateStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.07")),
                        new RateStep(LocalDate.of(2022, 1, 15), new BigDecimal("0.08"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule stepSched = ScheduleGenerator.generate(stepUp, calendars);
        assertThat(stepSched.periods()).extracting(CouponPeriod::totalCashflow)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("6"), new BigDecimal("7"), new BigDecimal("108"));

        TermSheet zero = new TermSheet(
                "ZERO-G4", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2026, 6, 30), LocalDate.of(2030, 6, 30),
                null, List.of(),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule zeroSched = ScheduleGenerator.generate(zero, calendars);
        assertThat(zeroSched.periods()).hasSize(1);
        assertThat(zeroSched.periods().get(0).totalCashflow()).isEqualByComparingTo("100");
    }

    private static TermSheet fixedBond(
            String issue, String maturity, Frequency freq, boolean eom, StubRule stub) {
        return new TermSheet(
                "VEC-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.parse(issue), LocalDate.parse(maturity),
                freq, List.of(new RateStep(LocalDate.parse(issue), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", eom, stub, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
    }

    private static void assertBoundaries(Schedule schedule, String... expectedDates) {
        List<CouponPeriod> periods = schedule.periods();
        assertThat(periods).hasSize(expectedDates.length - 1);
        assertThat(periods.get(0).accrualStart()).isEqualTo(LocalDate.parse(expectedDates[0]));
        for (int i = 0; i < periods.size(); i++) {
            assertThat(periods.get(i).accrualEnd()).isEqualTo(LocalDate.parse(expectedDates[i + 1]));
        }
    }
}
