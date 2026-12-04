package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden case G8 and round-trip property yield(price(y)) == y within 1e-10 (INV-03, Section 15.1-15.3).
 */
class RoundTripPropertyTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();
    private static final Offset<BigDecimal> YIELD_TOL = Offset.offset(new BigDecimal("1e-10"));

    @Test
    void goldenG8RoundTripCleanPriceMatchesYield() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);

        PricingResult solved = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                CALENDARS).result();

        assertThat(solved.yield()).isCloseTo(new BigDecimal("0.065000000000"), YIELD_TOL);
        assertThat(solved.solver()).isNotNull();
        assertThat(solved.solver().verdict()).isEqualTo(OracleVerdict.AGREE);
    }

    @Property(tries = 1000)
    void yieldFromPriceRoundTripsWithin1e10(@ForAll("roundTripCases") RoundTripCase tc) {
        Schedule schedule = ScheduleGenerator.generate(tc.ts(), CALENDARS);
        NumericPolicy highPrecisionInput = new NumericPolicy(
                34, java.math.RoundingMode.HALF_EVEN, 16, 12, 10, 16,
                NumericPolicy.DEFAULT.yLo(), NumericPolicy.DEFAULT.yHi(),
                NumericPolicy.DEFAULT.yieldTol(), NumericPolicy.DEFAULT.priceTol(),
                NumericPolicy.DEFAULT.brentXTol(), NumericPolicy.DEFAULT.agreeYieldTol(),
                NumericPolicy.DEFAULT.residualTol(), NumericPolicy.DEFAULT.oracleSampleRate(),
                CouponRounding.NONE, com.yubi.bondengine.domain.model.Tier.EXACT);
        PricingResult forward = PricingEngine.price(
                PricingRequest.forYield(tc.ts(), tc.settle(), tc.freq(), tc.yield(), highPrecisionInput),
                schedule).result();

        PricingResult inverse = PricingEngine.price(
                PricingRequest.forDirtyPrice(tc.ts(), tc.settle(), tc.freq(),
                        forward.dirtyPrice(), NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                schedule).result();

        assertThat(inverse.yield()).isCloseTo(tc.yield(), YIELD_TOL);
        assertThat(inverse.solver().verdict()).isEqualTo(OracleVerdict.AGREE);
    }

    @Provide
    Arbitrary<RoundTripCase> roundTripCases() {
        Arbitrary<InstrumentType> types = Arbitraries.of(InstrumentType.values());
        Arbitrary<Frequency> freqs = Arbitraries.of(Frequency.values());
        Arbitrary<DayCountConvention> dcs = Arbitraries.of(DayCountConvention.values());
        Arbitrary<BigDecimal> rates = Arbitraries.integers().between(1, 20).map(i -> BigDecimal.valueOf(i, 2));
        Arbitrary<BigDecimal> yields = Arbitraries.of(
                new BigDecimal("-0.01"), new BigDecimal("0"), new BigDecimal("0.0001"),
                new BigDecimal("0.0325"), new BigDecimal("0.075"), new BigDecimal("0.18"),
                new BigDecimal("0.50"));
        Arbitrary<Integer> years = Arbitraries.integers().between(2, 20);
        Arbitrary<Integer> settlePct = Arbitraries.integers().between(0, 85);

        return Combinators.combine(types, freqs, dcs, rates, yields, years, settlePct)
                .as((type, freq, dc, rate, yield, yr, sPct) -> {
                    LocalDate issue = LocalDate.of(2020, 3, 15);
                    LocalDate maturity = issue.plusYears(yr);
                    TermSheet ts = switch (type) {
                        case ZERO -> new TermSheet(
                                "RT-Z", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                                issue, maturity, null, List.of(), dc, BusinessDayConvention.UNADJUSTED,
                                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
                        case FIXED -> new TermSheet(
                                "RT-F", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                                issue, maturity, freq, List.of(new RateStep(issue, rate)),
                                dc, BusinessDayConvention.UNADJUSTED, "WEEKENDS", false, StubRule.NONE,
                                List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
                        case STEP_UP -> new TermSheet(
                                "RT-S", InstrumentType.STEP_UP, "USD", BigDecimal.valueOf(100),
                                issue, maturity, freq,
                                List.of(new RateStep(issue, rate),
                                        new RateStep(issue.plusYears(1), rate.add(new BigDecimal("0.01")))),
                                dc, BusinessDayConvention.UNADJUSTED, "WEEKENDS", false, StubRule.NONE,
                                List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
                        case AMORTIZING -> new TermSheet(
                                "RT-A", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                                issue, maturity, freq, List.of(new RateStep(issue, rate)),
                                dc, BusinessDayConvention.UNADJUSTED, "WEEKENDS", false, StubRule.NONE,
                                List.of(new AmortStep(issue.plusYears(1), new BigDecimal("0.3"))),
                                BigDecimal.valueOf(100), CouponRounding.NONE);
                    };
                    long days = java.time.temporal.ChronoUnit.DAYS.between(issue, maturity);
                    LocalDate settle = issue.plusDays((days * sPct) / 100);
                    return new RoundTripCase(ts, settle, freq, yield);
                });
    }

    record RoundTripCase(TermSheet ts, LocalDate settle, Frequency freq, BigDecimal yield) {
    }
}
