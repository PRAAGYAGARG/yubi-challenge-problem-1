package com.yubi.bondengine.domain.pricing;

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
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Golden pricing cases G1-G6 and invariants INV-05, INV-06, INV-07 (Section 15.1, 15.3).
 */
class GoldenPricingTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();
    private static final Offset<BigDecimal> PRICE_TOL = Offset.offset(new BigDecimal("1e-8"));
    private static final Offset<BigDecimal> PAR_TOL = Offset.offset(new BigDecimal("1e-10"));

    @Test
    void goldenG1ExcelParityAndRiskMetrics() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);

        PricingEngine.PricingOutcome out = PricingEngine.price(
                PricingRequest.forYield(g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.065"), NumericPolicy.DEFAULT),
                CALENDARS);
        PricingResult r = out.result();

        assertThat(out.remaining().flows()).hasSize(20);
        assertThat(out.remaining().w()).isCloseTo(new BigDecimal("0.5"), PRICE_TOL);
        assertThat(r.cleanPrice()).isCloseTo(new BigDecimal("94.6343616213"), PRICE_TOL);
        assertThat(r.dirtyPrice()).isCloseTo(new BigDecimal("96.0718616213"), PRICE_TOL);
        assertThat(r.accruedInterest()).isCloseTo(new BigDecimal("1.4375"), PRICE_TOL);
        assertRelativeClose(r.risk().modifiedDuration(), new BigDecimal("7.1830360255"));
        assertRelativeClose(r.risk().macaulayDuration(), new BigDecimal("7.4164846964"));
        assertRelativeClose(r.risk().convexity(), new BigDecimal("64.8977445731"));
        assertRelativeClose(r.risk().dv01(), new BigDecimal("0.0690087643"));
    }

    @Test
    void goldenG2ToG6MatchIndependentReference() {
        TermSheet g2 = new TermSheet(
                "G2", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.10"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingEngine.PricingOutcome o2 = PricingEngine.price(
                PricingRequest.forYield(g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.08"), NumericPolicy.DEFAULT),
                CALENDARS);
        assertThat(o2.remaining().flows()).hasSize(10);
        assertThat(o2.remaining().w()).isCloseTo(BigDecimal.ONE, PRICE_TOL);
        assertThat(o2.result().accruedInterest()).isEqualByComparingTo("0");
        assertThat(o2.result().cleanPrice()).isCloseTo(new BigDecimal("108.1108957794"), PRICE_TOL);
        assertThat(o2.result().dirtyPrice()).isCloseTo(new BigDecimal("108.1108957794"), PRICE_TOL);

        TermSheet g3 = new TermSheet(
                "G3", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.08"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult r3 = PricingEngine.price(
                PricingRequest.forYield(g3, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.08"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(r3.cleanPrice()).isCloseTo(BigDecimal.valueOf(100), PAR_TOL);

        TermSheet g4 = new TermSheet(
                "G4", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2026, 6, 30), LocalDate.of(2030, 6, 30),
                null, List.of(),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult r4 = PricingEngine.price(
                PricingRequest.forYield(g4, LocalDate.of(2026, 6, 30), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.07"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(r4.accruedInterest()).isEqualByComparingTo("0");
        assertThat(r4.cleanPrice()).isCloseTo(new BigDecimal("75.9411556216"), PRICE_TOL);

        TermSheet g5 = new TermSheet(
                "G5", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.09"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(
                        new AmortStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.4")),
                        new AmortStep(LocalDate.of(2022, 1, 15), new BigDecimal("0.3"))),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult r5 = PricingEngine.price(
                PricingRequest.forYield(g5, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                        new BigDecimal("0.10"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(r5.dirtyPrice()).isCloseTo(new BigDecimal("98.3696468820"), PRICE_TOL);

        TermSheet g6 = new TermSheet(
                "G6", InstrumentType.STEP_UP, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(
                        new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.06")),
                        new RateStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.07")),
                        new RateStep(LocalDate.of(2022, 1, 15), new BigDecimal("0.08"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult r6 = PricingEngine.price(
                PricingRequest.forYield(g6, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                        new BigDecimal("0.07"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(r6.dirtyPrice()).isCloseTo(new BigDecimal("99.8817184376"), PRICE_TOL);
    }

    @Test
    void settlementAndYieldBoundaryErrors() {
        TermSheet ts = new TermSheet(
                "ERR-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2020, 1, 14), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.05"), NumericPolicy.DEFAULT),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.SETTLEMENT_BEFORE_ISSUE);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2025, 1, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.05"), NumericPolicy.DEFAULT),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.BOND_MATURED);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                        new BigDecimal("0.05"), NumericPolicy.DEFAULT),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.UNSUPPORTED_COMBINATION);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("-2.0"), NumericPolicy.DEFAULT),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("-2.0"), NumericPolicy.DEFAULT.withTier(com.yubi.bondengine.domain.model.Tier.FAST)),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forYield(ts, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        null, NumericPolicy.DEFAULT),
                CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        PricingRequest cleanReq = new PricingRequest(
                ts, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                com.yubi.bondengine.domain.model.PricingMode.CLEAN_PRICE,
                null, null, null, null, null, null, null, null,
                NumericPolicy.DEFAULT, com.yubi.bondengine.domain.solver.OracleMode.ALWAYS, false, false);
        assertThatThrownBy(() -> PricingEngine.price(cleanReq, com.yubi.bondengine.domain.calendar.WeekendCalendar.INSTANCE))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void amortizingSettlementAfterStepAndShortStubsWithEom() {
        TermSheet amort = new TermSheet(
                "AMORT-POST", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.09"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(
                        new AmortStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.4")),
                        new AmortStep(LocalDate.of(2022, 1, 15), new BigDecimal("0.3"))),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult postStep = PricingEngine.price(
                PricingRequest.forYield(amort, LocalDate.of(2021, 6, 15), Frequency.ANNUAL,
                        new BigDecimal("0.09"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(postStep.outstandingAtSettlement()).isEqualByComparingTo("60");

        TermSheet shortFirstEom = new TermSheet(
                "SF-EOM", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2025, 10, 10), LocalDate.of(2027, 2, 28),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2025, 10, 10), new BigDecimal("0.06"))),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.SHORT_FIRST, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult sfRes = PricingEngine.price(
                PricingRequest.forYield(shortFirstEom, LocalDate.of(2025, 11, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.06"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(sfRes.accruedInterest()).isGreaterThan(BigDecimal.ZERO);

        TermSheet shortLastEom = new TermSheet(
                "SL-EOM", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2025, 8, 31), LocalDate.of(2027, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2025, 8, 31), new BigDecimal("0.06"))),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.SHORT_LAST, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingResult slRes = PricingEngine.price(
                PricingRequest.forYield(shortLastEom, LocalDate.of(2026, 10, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.06"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(slRes.accruedInterest()).isGreaterThan(BigDecimal.ZERO);
    }

    @Property(tries = 500)
    void parBondsPriceAtHundredWhenCouponEqualsYieldOnCouponDate(
            @ForAll("parConventions") DayCountConvention dc,
            @ForAll Frequency freq,
            @ForAll("couponRates") BigDecimal coupon) {
        LocalDate issue = LocalDate.of(2020, 1, 15);
        LocalDate maturity = issue.plusYears(5);
        TermSheet ts = new TermSheet(
                "PAR-PROP", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                issue, maturity, freq,
                List.of(new RateStep(issue, coupon)),
                dc, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule schedule = ScheduleGenerator.generate(ts, CALENDARS);
        LocalDate settle = schedule.periods().get(1).accrualStart();
        PricingResult r = PricingEngine.price(
                PricingRequest.forYield(ts, settle, freq, coupon, NumericPolicy.DEFAULT),
                schedule).result();
        assertThat(r.accruedInterest()).isEqualByComparingTo("0");
        assertThat(r.cleanPrice()).isCloseTo(BigDecimal.valueOf(100), PAR_TOL);
    }

    @Test
    void settlementOnMidLifeCouponDateHasZeroAccruedAndParCleanPrice() {
        TermSheet g1 = new TermSheet(
                "COUPON-DATE-MID", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingEngine.PricingOutcome out = PricingEngine.price(
                PricingRequest.forYield(g1, LocalDate.of(2008, 5, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.0575"), NumericPolicy.DEFAULT),
                CALENDARS);
        assertThat(out.remaining().flows()).hasSize(19);
        assertThat(out.result().accruedInterest()).isEqualByComparingTo("0");
        assertThat(out.result().cleanPrice()).isCloseTo(BigDecimal.valueOf(100), PAR_TOL);
        assertThat(out.result().dirtyPrice()).isCloseTo(out.result().cleanPrice(), PAR_TOL);
    }

    @Property(tries = 500)
    void zeroCouponOnSyntheticGridMatchesClosedForm(
            @ForAll Frequency compoundingFreq,
            @ForAll("yields") BigDecimal yield,
            @ForAll("gridPeriods") int periods) {
        LocalDate issue = LocalDate.of(2020, 1, 15);
        LocalDate maturity = issue.plusMonths((long) periods * compoundingFreq.monthsPerPeriod());
        TermSheet ts = new TermSheet(
                "ZERO-PROP", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                issue, maturity, null, List.of(),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingEngine.PricingOutcome out = PricingEngine.price(
                PricingRequest.forYield(ts, issue, compoundingFreq, yield, NumericPolicy.DEFAULT),
                CALENDARS);
        BigDecimal ref = ReferencePricer.dirtyPrice(
                out.remaining().flows(),
                out.remaining().taus(),
                yield,
                compoundingFreq.periodsPerYear(),
                out.result().outstandingAtSettlement());
        assertThat(out.result().cleanPrice()).isCloseTo(ref, PRICE_TOL);
        assertThat(out.result().accruedInterest()).isEqualByComparingTo("0");
    }

    @Property(tries = 500)
    void cleanPlusAccruedEqualsDirtyAndAccruedIsBounded(
            @ForAll Frequency freq,
            @ForAll("couponRates") BigDecimal coupon,
            @ForAll("yields") BigDecimal yield,
            @ForAll("dayOffsets") int settleDays) {
        LocalDate issue = LocalDate.of(2021, 3, 15);
        LocalDate maturity = issue.plusYears(4);
        TermSheet ts = new TermSheet(
                "AI-PROP", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                issue, maturity, freq, List.of(new RateStep(issue, coupon)),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule schedule = ScheduleGenerator.generate(ts, CALENDARS);
        LocalDate settle = issue.plusDays(settleDays % (4 * 365));
        PricingEngine.PricingOutcome out = PricingEngine.price(
                PricingRequest.forYield(ts, settle, freq, yield, NumericPolicy.DEFAULT),
                schedule);
        PricingResult r = out.result();
        assertThat(r.cleanPrice().add(r.accruedInterest()))
                .isCloseTo(r.dirtyPrice(), Offset.offset(new BigDecimal("1e-9")));
        CouponPeriod current = out.remaining().currentPeriod();
        assertThat(r.accruedInterest()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(r.accruedInterest()).isLessThanOrEqualTo(
                current.couponAmount().add(new BigDecimal("1e-8")));
        if (settle.equals(current.accrualStart())) {
            assertThat(r.accruedInterest()).isEqualByComparingTo("0");
        }
    }

    @Provide
    Arbitrary<DayCountConvention> parConventions() {
        return Arbitraries.of(
                DayCountConvention.THIRTY_360_US,
                DayCountConvention.THIRTY_E_360,
                DayCountConvention.ACT_ACT_ICMA);
    }

    @Provide
    Arbitrary<BigDecimal> couponRates() {
        return Arbitraries.integers().between(1, 20).map(i -> BigDecimal.valueOf(i, 2));
    }

    @Provide
    Arbitrary<BigDecimal> yields() {
        return Combinators.combine(Arbitraries.integers().between(-1, 50), Arbitraries.of(0))
                .as((bpsPct, ignored) -> BigDecimal.valueOf(bpsPct, 2));
    }

    @Provide
    Arbitrary<Integer> gridPeriods() {
        return Arbitraries.integers().between(1, 20);
    }

    @Provide
    Arbitrary<Integer> dayOffsets() {
        return Arbitraries.integers().between(0, 1400);
    }

    private static void assertRelativeClose(BigDecimal actual, BigDecimal expected) {
        BigDecimal diff = actual.subtract(expected).abs();
        BigDecimal rel = diff.divide(expected.abs(), MathContext.DECIMAL128);
        assertThat(rel).isLessThan(new BigDecimal("1e-6"));
    }
}
