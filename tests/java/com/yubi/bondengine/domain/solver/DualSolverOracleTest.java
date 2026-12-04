package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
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
import com.yubi.bondengine.domain.pricing.Accrual;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DualSolverOracleTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Test
    void oracleModesSampledOffFastAndPriceOutOfRange() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule sched = ScheduleGenerator.generate(g1, CALENDARS);
        LocalDate settle = LocalDate.of(2008, 2, 15);

        PricingResult offRes = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.OFF),
                sched).result();
        assertThat(offRes.solver().verdict()).isEqualTo(OracleVerdict.SKIPPED);
        assertThat(offRes.yield()).isEqualByComparingTo("0.065000000000");

        // Sampled with firstByte=0x00 (0/256 < 0.10) runs verifier; 0xFF (255/256 >= 0.10) skips
        PricingResult sampledHit = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.SAMPLED),
                sched, new DualSolverOracle(), "00deadbeef").result();
        assertThat(sampledHit.solver().verdict()).isEqualTo(OracleVerdict.AGREE);

        PricingResult sampledSkip = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.SAMPLED),
                sched, new DualSolverOracle(), "ffdeadbeef").result();
        assertThat(sampledSkip.solver().verdict()).isEqualTo(OracleVerdict.SKIPPED);

        PricingResult fastTier = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT.withTier(Tier.FAST), OracleMode.ALWAYS),
                sched).result();
        assertThat(fastTier.solver().tier()).isEqualTo(Tier.FAST);
        assertThat(fastTier.yield()).isEqualByComparingTo("0.065000000000");

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forDirtyPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("100000"), NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                sched))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.PRICE_OUT_OF_RANGE);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forDirtyPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.0001"), NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                sched))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.PRICE_OUT_OF_RANGE);

        assertThatThrownBy(() -> PricingEngine.price(
                PricingRequest.forDirtyPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        null, NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                sched))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Null/short inputHash defaults to running verifier in SAMPLED mode
        PricingResult sampledNullHash = PricingEngine.price(
                PricingRequest.forCleanPrice(g1, settle, Frequency.SEMI_ANNUAL,
                        new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.SAMPLED),
                sched, new DualSolverOracle(), null).result();
        assertThat(sampledNullHash.solver().verdict()).isEqualTo(OracleVerdict.AGREE);
    }

    @Test
    void illConditionedOneDayMaturityTriggersResidualAgreementNotDiverged() {
        TermSheet oneDay = new TermSheet(
                "ONE-DAY", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2025, 1, 15), LocalDate.of(2025, 7, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2025, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.ACT_365F, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule sched = ScheduleGenerator.generate(oneDay, CALENDARS);
        LocalDate settle = LocalDate.of(2025, 7, 14);
        Remaining rem = Remaining.compute(oneDay, sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(oneDay, settle, MathContext.DECIMAL128);

        // Simulate a 5e-9 yield discrepancy on a 1-day bond where exact residual is < 1e-8
        YieldSolver primaryWithTinyNoise = ctx -> {
            SolveResult exact = new NewtonSolver().solve(ctx);
            return SolveResult.success(exact.root().add(new BigDecimal("5e-9")), exact.iterations());
        };
        DualSolverOracle oracle = new DualSolverOracle(primaryWithTinyNoise, new BrentSolver());
        PricingResult forward = PricingEngine.price(
                PricingRequest.forYield(oneDay, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.05"), NumericPolicy.DEFAULT),
                sched).result();
        OracleResult res = oracle.solve(
                rem, out, forward.dirtyPrice(), new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.ALWAYS, null).oracleResult();
        assertThat(res.verdict()).isEqualTo(OracleVerdict.AGREE);
        assertThat(res.illConditioned()).isTrue();
    }
}
