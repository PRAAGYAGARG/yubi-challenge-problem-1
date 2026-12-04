package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.HolidayCalendar;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-based schedule invariants (INV-11, Section 15.2).
 */
class SchedulePropertyTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Property(tries = 500)
    void generatedSchedulesSatisfyContiguityBusinessDaysAndPrincipalConservation(
            @ForAll("validTermSheets") TermSheet ts) {
        Schedule schedule = ScheduleGenerator.generate(ts, CALENDARS);
        List<CouponPeriod> periods = schedule.periods();
        HolidayCalendar calendar = CALENDARS.get(ts.calendarId());

        assertThat(periods).isNotEmpty();
        assertThat(periods.size()).isLessThanOrEqualTo(ScheduleValidator.MAX_PERIODS);
        assertThat(periods.get(0).accrualStart()).isEqualTo(ts.issueDate());
        assertThat(periods.get(periods.size() - 1).accrualEnd()).isEqualTo(ts.maturityDate());

        BigDecimal principalSum = BigDecimal.ZERO;
        for (int i = 0; i < periods.size(); i++) {
            CouponPeriod p = periods.get(i);
            assertThat(p.index()).isEqualTo(i + 1);
            assertThat(p.accrualStart()).isBefore(p.accrualEnd());
            if (i > 0) {
                assertThat(p.accrualStart()).isEqualTo(periods.get(i - 1).accrualEnd());
            }
            if (ts.businessDayConvention() != BusinessDayConvention.UNADJUSTED) {
                assertThat(calendar.isBusinessDay(p.paymentDate())).isTrue();
            }
            if (ts.businessDayConvention() == BusinessDayConvention.MODIFIED_FOLLOWING) {
                assertThat(p.paymentDate().getMonth()).isEqualTo(p.accrualEnd().getMonth());
                assertThat(p.paymentDate().getYear()).isEqualTo(p.accrualEnd().getYear());
            }
            assertThat(p.dcf()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            principalSum = principalSum.add(p.principalAmount());
        }

        BigDecimal expectedPrincipal = ts.faceValue()
                .multiply(ts.redemptionPercent())
                .divide(BigDecimal.valueOf(100), 12, java.math.RoundingMode.HALF_EVEN);
        if (ts.type() != InstrumentType.AMORTIZING) {
            assertThat(principalSum).isCloseTo(expectedPrincipal, org.assertj.core.data.Offset.offset(new BigDecimal("1e-8")));
        } else {
            BigDecimal amortSum = ts.amortization().stream()
                    .map(AmortStep::principalFraction)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(amortSum).isLessThan(BigDecimal.ONE);
            BigDecimal expectedAmortPrincipal = ts.faceValue().multiply(amortSum)
                    .add(ts.faceValue().multiply(BigDecimal.ONE.subtract(amortSum))
                            .multiply(ts.redemptionPercent()).divide(BigDecimal.valueOf(100), 12, java.math.RoundingMode.HALF_EVEN));
            assertThat(principalSum).isCloseTo(expectedAmortPrincipal, org.assertj.core.data.Offset.offset(new BigDecimal("1e-8")));
        }
    }

    @Provide
    Arbitrary<TermSheet> validTermSheets() {
        Arbitrary<InstrumentType> types = Arbitraries.of(InstrumentType.values());
        Arbitrary<Frequency> freqs = Arbitraries.of(Frequency.values());
        Arbitrary<LocalDate> issues = Arbitraries.integers().between(0, 12000)
                .map(d -> LocalDate.of(2000, 1, 1).plusDays(d));
        Arbitrary<Integer> years = Arbitraries.integers().between(1, 20);
        Arbitrary<DayCountConvention> dayCounts = Arbitraries.of(DayCountConvention.values());
        Arbitrary<BusinessDayConvention> bdcs = Arbitraries.of(BusinessDayConvention.values());
        Arbitrary<String> calendarIds = Arbitraries.of("WEEKENDS", "IN-SAMPLE");
        Arbitrary<Boolean> eoms = Arbitraries.of(true, false);
        Arbitrary<Integer> stubShiftDays = Arbitraries.of(0, 0, 0, 12, 25);
        Arbitrary<Long> seeds = Arbitraries.longs();

        return Combinators.combine(types, freqs, issues, years, dayCounts, bdcs, calendarIds, eoms)
                .flatAs((type, freq, issue, yr, dc, bdc, calId, eom) ->
                        Combinators.combine(stubShiftDays, seeds).as((shift, seed) -> {
                            Random rng = new Random(seed);
                            LocalDate baseIssue = eom
                                    ? issue.withDayOfMonth(issue.lengthOfMonth())
                                    : (issue.getMonthValue() == 2 && issue.getDayOfMonth() == 29
                                            ? issue.withDayOfMonth(28)
                                            : issue);
                            LocalDate maturity = baseIssue.plusYears(yr);
                            if (eom) {
                                maturity = maturity.withDayOfMonth(maturity.lengthOfMonth());
                            }
                            LocalDate finalIssue = shift > 0 ? baseIssue.plusDays(shift) : baseIssue;
                            LocalDate finalMaturity = !maturity.isAfter(finalIssue)
                                    ? finalIssue.plusYears(2)
                                    : maturity;

                            StubRule stubRule;
                            if (shift == 0) {
                                stubRule = StubRule.NONE;
                            } else if (dc == DayCountConvention.ACT_ACT_ICMA) {
                                stubRule = rng.nextBoolean() ? StubRule.SHORT_FIRST : StubRule.SHORT_LAST;
                            } else {
                                stubRule = StubRule.values()[1 + rng.nextInt(4)];
                            }

                            InstrumentType finalType = type;
                            Frequency effFreq = finalType == InstrumentType.ZERO ? null : freq;
                            List<RateStep> rates = buildRates(finalType, finalIssue, finalMaturity, rng);
                            List<AmortStep> amort = List.of();
                            if (finalType == InstrumentType.AMORTIZING) {
                                TermSheet probe = new TermSheet(
                                        "PROBE", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                                        finalIssue, finalMaturity, effFreq, rates, dc, bdc, calId, eom, stubRule,
                                        List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
                                Schedule sched = ScheduleGenerator.generate(probe, CALENDARS);
                                if (sched.periods().size() >= 2) {
                                    LocalDate d0 = sched.periods().get(0).accrualEnd();
                                    amort = List.of(new AmortStep(d0, new BigDecimal("0.25")));
                                } else {
                                    finalType = InstrumentType.FIXED;
                                }
                            }
                            return new TermSheet(
                                    "PROP-1", finalType, "USD", BigDecimal.valueOf(100),
                                    finalIssue, finalMaturity, effFreq, rates, dc, bdc, calId, eom, stubRule,
                                    amort, BigDecimal.valueOf(100), CouponRounding.NONE);
                        }));
    }

    private static List<RateStep> buildRates(InstrumentType type, LocalDate issue, LocalDate maturity, Random rng) {
        if (type == InstrumentType.ZERO) {
            return List.of();
        }
        BigDecimal r0 = BigDecimal.valueOf(1 + rng.nextInt(20), 2);
        if (type == InstrumentType.STEP_UP) {
            List<RateStep> list = new ArrayList<>();
            list.add(new RateStep(issue, r0));
            LocalDate step2 = issue.plusMonths(6);
            if (!step2.isBefore(maturity)) {
                step2 = issue.plusDays(1);
            }
            list.add(new RateStep(step2, r0.add(new BigDecimal("0.01"))));
            return list;
        }
        return List.of(new RateStep(issue, r0));
    }
}
