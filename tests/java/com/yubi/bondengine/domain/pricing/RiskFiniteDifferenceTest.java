package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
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
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Central finite-difference verification of analytic risk measures (INV-08, Section 6.6).
 */
class RiskFiniteDifferenceTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();
    private static final BigDecimal H = new BigDecimal("1e-5");
    private static final BigDecimal TWO_H = new BigDecimal("2e-5");
    private static final BigDecimal H_SQ = new BigDecimal("1e-10");
    private static final BigDecimal ONE_BP = new BigDecimal("0.0001");
    private static final MathContext MC = MathContext.DECIMAL128;

    @Property(tries = 500)
    void analyticDurationConvexityAndDv01MatchCentralFiniteDifferences(
            @ForAll Frequency freq,
            @ForAll("rates") BigDecimal coupon,
            @ForAll("rates") BigDecimal yield) {
        LocalDate issue = LocalDate.of(2020, 5, 15);
        LocalDate maturity = issue.plusYears(8);
        LocalDate settle = LocalDate.of(2021, 7, 20);

        TermSheet ts = new TermSheet(
                "FD-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                issue, maturity, freq, List.of(new RateStep(issue, coupon)),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule schedule = ScheduleGenerator.generate(ts, CALENDARS);

        PricingResult mid = priceUnrounded(ts, schedule, settle, freq, yield);
        PricingResult up = priceUnrounded(ts, schedule, settle, freq, yield.add(H));
        PricingResult down = priceUnrounded(ts, schedule, settle, freq, yield.subtract(H));

        BigDecimal p0 = mid.dirtyPrice();
        BigDecimal dPdyFd = up.dirtyPrice().subtract(down.dirtyPrice(), MC).divide(TWO_H, MC);
        BigDecimal d2Pdy2Fd = up.dirtyPrice()
                .subtract(p0.multiply(BigDecimal.valueOf(2), MC), MC)
                .add(down.dirtyPrice(), MC)
                .divide(H_SQ, MC);

        BigDecimal modDurFd = dPdyFd.negate().divide(p0, MC);
        BigDecimal macDurFd = modDurFd.multiply(
                BigDecimal.ONE.add(yield.divide(BigDecimal.valueOf(freq.periodsPerYear()), MC), MC), MC);
        BigDecimal convexityFd = d2Pdy2Fd.divide(p0, MC);
        BigDecimal dv01Fd = dPdyFd.negate().multiply(ONE_BP, MC);

        assertRelClose(mid.risk().modifiedDuration(), modDurFd);
        assertRelClose(mid.risk().macaulayDuration(), macDurFd);
        assertRelClose(mid.risk().convexity(), convexityFd);
        assertRelClose(mid.risk().dv01(), dv01Fd);
    }

    private static PricingResult priceUnrounded(
            TermSheet ts, Schedule schedule, LocalDate settle, Frequency freq, BigDecimal yield) {
        NumericPolicy highScale = new NumericPolicy(
                34, java.math.RoundingMode.HALF_EVEN, 20, 20, 20, 20,
                NumericPolicy.DEFAULT.yLo(), NumericPolicy.DEFAULT.yHi(),
                NumericPolicy.DEFAULT.yieldTol(), NumericPolicy.DEFAULT.priceTol(),
                NumericPolicy.DEFAULT.brentXTol(), NumericPolicy.DEFAULT.agreeYieldTol(),
                NumericPolicy.DEFAULT.residualTol(), NumericPolicy.DEFAULT.oracleSampleRate(),
                CouponRounding.NONE, com.yubi.bondengine.domain.model.Tier.EXACT);
        return PricingEngine.price(
                PricingRequest.forYield(ts, settle, freq, yield, highScale), schedule).result();
    }

    private static void assertRelClose(BigDecimal actual, BigDecimal expected) {
        BigDecimal rel = actual.subtract(expected, MC).abs().divide(expected.abs(), MC);
        assertThat(rel).isLessThan(new BigDecimal("1e-6"));
    }

    @Provide
    Arbitrary<BigDecimal> rates() {
        return Arbitraries.integers().between(1, 20).map(i -> BigDecimal.valueOf(i, 2));
    }
}
