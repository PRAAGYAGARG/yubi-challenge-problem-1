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
import com.yubi.bondengine.domain.model.Tier;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Monotonicity (INV-06) and FAST vs EXACT + ReferencePricer parity (INV-03) property tests.
 */
class KernelParityPropertyTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Property(tries = 1000)
    void fastAndExactKernelsAgreeWithin1e9AndMatchReferencePricer(
            @ForAll("requests") PricingInputs inputs) {
        Schedule schedule = ScheduleGenerator.generate(inputs.ts(), CALENDARS);
        PricingEngine.PricingOutcome exactOut = PricingEngine.price(
                PricingRequest.forYield(inputs.ts(), inputs.settle(), inputs.freq(), inputs.yield(), NumericPolicy.DEFAULT),
                schedule);
        PricingResult fastRes = PricingEngine.price(
                PricingRequest.forYield(inputs.ts(), inputs.settle(), inputs.freq(), inputs.yield(),
                        NumericPolicy.DEFAULT.withTier(Tier.FAST)),
                schedule).result();

        assertThat(fastRes.dirtyPrice().subtract(exactOut.result().dirtyPrice()).abs())
                .isLessThanOrEqualTo(new BigDecimal("1e-9"));

        BigDecimal refDirty = ReferencePricer.dirtyPrice(
                exactOut.remaining().flows(),
                exactOut.remaining().taus(),
                inputs.yield(),
                inputs.freq().periodsPerYear(),
                exactOut.result().outstandingAtSettlement());
        assertThat(exactOut.result().dirtyPrice())
                .isCloseTo(refDirty, Offset.offset(new BigDecimal("1e-8")));
    }

    @Property(tries = 500)
    void priceIsStrictlyDecreasingInYield(
            @ForAll("requests") PricingInputs inputs,
            @ForAll("deltaYields") BigDecimal delta) {
        Schedule schedule = ScheduleGenerator.generate(inputs.ts(), CALENDARS);
        PricingResult lowY = PricingEngine.price(
                PricingRequest.forYield(inputs.ts(), inputs.settle(), inputs.freq(), inputs.yield(), NumericPolicy.DEFAULT),
                schedule).result();
        PricingResult highY = PricingEngine.price(
                PricingRequest.forYield(inputs.ts(), inputs.settle(), inputs.freq(), inputs.yield().add(delta),
                        NumericPolicy.DEFAULT),
                schedule).result();
        assertThat(highY.dirtyPrice()).isLessThan(lowY.dirtyPrice());
    }

    @Provide
    Arbitrary<PricingInputs> requests() {
        Arbitrary<Frequency> freqs = Arbitraries.of(Frequency.values());
        Arbitrary<DayCountConvention> dcs = Arbitraries.of(DayCountConvention.values());
        Arbitrary<BigDecimal> rates = Arbitraries.integers().between(0, 20).map(i -> BigDecimal.valueOf(i, 2));
        Arbitrary<BigDecimal> yields = Arbitraries.of(
                new BigDecimal("-0.01"), new BigDecimal("0"), new BigDecimal("0.0001"),
                new BigDecimal("0.05"), new BigDecimal("0.12"), new BigDecimal("0.50"));
        Arbitrary<Integer> years = Arbitraries.integers().between(1, 25);
        Arbitrary<Integer> settlePct = Arbitraries.integers().between(0, 95);
        Arbitrary<Boolean> zeroFlag = Arbitraries.of(false, false, false, true);

        return Combinators.combine(freqs, dcs, rates, yields, years, settlePct, zeroFlag)
                .as((freq, dc, rate, yield, yr, sPct, isZero) -> {
                    LocalDate issue = LocalDate.of(2015, 2, 28);
                    LocalDate maturity = issue.plusYears(yr);
                    TermSheet ts = isZero
                            ? new TermSheet("P-Z", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                                    issue, maturity, null, List.of(), dc, BusinessDayConvention.UNADJUSTED,
                                    "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE)
                            : new TermSheet("P-F", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                                    issue, maturity, freq, List.of(new RateStep(issue, rate)),
                                    dc, BusinessDayConvention.UNADJUSTED, "WEEKENDS", false, StubRule.NONE,
                                    List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
                    long totalDays = java.time.temporal.ChronoUnit.DAYS.between(issue, maturity);
                    LocalDate settle = issue.plusDays(Math.max(0, (totalDays * sPct) / 100));
                    return new PricingInputs(ts, settle, freq, yield);
                });
    }

    @Provide
    Arbitrary<BigDecimal> deltaYields() {
        return Arbitraries.integers().between(1, 500).map(bps -> BigDecimal.valueOf(bps, 4));
    }

    record PricingInputs(TermSheet ts, LocalDate settle, Frequency freq, BigDecimal yield) {
    }
}
