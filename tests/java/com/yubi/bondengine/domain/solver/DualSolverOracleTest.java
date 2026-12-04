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

        // Sampling threshold exact equality: "10dead" -> 16/256 = 0.0625; ratio < 0.0625 is false (strict <)
        assertThat(DualSolverOracle.shouldSample("19dead", new BigDecimal("0.10"))).isTrue();
        assertThat(DualSolverOracle.shouldSample("1adead", new BigDecimal("0.10"))).isFalse();
        assertThat(DualSolverOracle.shouldSample("10dead", new BigDecimal("0.0625"))).isFalse();
        assertThat(DualSolverOracle.shouldSample("a", new BigDecimal("0.10"))).isTrue();
        assertThat(DualSolverOracle.shouldSample("ff", new BigDecimal("0.10"))).isFalse();
    }

    @Test
    void exactToleranceAndBracketBoundariesKillComparisonMutants() {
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
        Remaining rem = Remaining.compute(g1, sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(g1, settle, MathContext.DECIMAL128);
        PricingResult fwd = PricingEngine.price(
                PricingRequest.forYield(g1, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT),
                sched).result();

        // Exact agreeYieldTol (1e-10) boundary -> still AGREE, not DIVERGED or illConditioned
        YieldSolver exactGapNewton = ctx -> SolveResult.success(
                new BrentSolver().solve(ctx).root().add(NumericPolicy.DEFAULT.agreeYieldTol()), 4);
        OracleResult boundaryAgree = new DualSolverOracle(exactGapNewton, new BrentSolver())
                .solve(rem, out, fwd.dirtyPrice(), new BigDecimal("0.0575"), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(boundaryAgree.verdict()).isEqualTo(OracleVerdict.AGREE);
        assertThat(boundaryAgree.illConditioned()).isFalse();

        // Exact residualTol boundary on resN and resB -> AGREE + illConditioned (kills <= vs <)
        BigDecimal trueYield = new BigDecimal("0.065");
        BigDecimal perturbedYield = new BigDecimal("0.065001");
        BigDecimal perturbedPrice = BigDecimal.valueOf(100)
                .multiply(com.yubi.bondengine.domain.pricing.ExactKernel.INSTANCE
                        .evaluate(rem, perturbedYield, NumericPolicy.DEFAULT.mathContext()).dirtyValue(),
                        NumericPolicy.DEFAULT.mathContext())
                .divide(out, NumericPolicy.DEFAULT.mathContext());
        BigDecimal exactDiff = perturbedPrice.subtract(fwd.dirtyPrice(), NumericPolicy.DEFAULT.mathContext()).abs();
        NumericPolicy exactResPolicy = new NumericPolicy(
                NumericPolicy.DEFAULT.precision(), NumericPolicy.DEFAULT.rounding(),
                NumericPolicy.DEFAULT.priceScale(), NumericPolicy.DEFAULT.yieldScale(),
                NumericPolicy.DEFAULT.riskScale(), NumericPolicy.DEFAULT.dfScale(),
                NumericPolicy.DEFAULT.yLo(), NumericPolicy.DEFAULT.yHi(),
                NumericPolicy.DEFAULT.yieldTol(), NumericPolicy.DEFAULT.priceTol(),
                NumericPolicy.DEFAULT.brentXTol(), NumericPolicy.DEFAULT.agreeYieldTol(),
                exactDiff, NumericPolicy.DEFAULT.oracleSampleRate(),
                NumericPolicy.DEFAULT.couponRounding(), NumericPolicy.DEFAULT.tier());
        YieldSolver sPerturbed = ctx -> SolveResult.success(perturbedYield, 4);
        YieldSolver sTrue = ctx -> SolveResult.success(trueYield, 5);
        OracleResult resNExact = new DualSolverOracle(sPerturbed, sTrue)
                .solve(rem, out, fwd.dirtyPrice(), trueYield, exactResPolicy, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(resNExact.verdict()).isEqualTo(OracleVerdict.AGREE);
        assertThat(resNExact.illConditioned()).isTrue();
        OracleResult resBExact = new DualSolverOracle(sTrue, sPerturbed)
                .solve(rem, out, fwd.dirtyPrice(), trueYield, exactResPolicy, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(resBExact.verdict()).isEqualTo(OracleVerdict.AGREE);
        assertThat(resBExact.illConditioned()).isTrue();

        // Residual mismatch on one side even when the other side matches within residualTol -> DIVERGED
        YieldSolver cleanBrent = ctx -> SolveResult.success(new BigDecimal("0.065"), 5);
        YieldSolver noisyNewton = ctx -> SolveResult.success(new BigDecimal("0.066"), 5);
        OracleResult oneBadResidual = new DualSolverOracle(noisyNewton, cleanBrent)
                .solve(rem, out, fwd.dirtyPrice(), new BigDecimal("0.0575"), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(oneBadResidual.verdict()).isEqualTo(OracleVerdict.DIVERGED);

        OracleResult otherBadResidual = new DualSolverOracle(cleanBrent, noisyNewton)
                .solve(rem, out, fwd.dirtyPrice(), new BigDecimal("0.0575"), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(otherBadResidual.verdict()).isEqualTo(OracleVerdict.DIVERGED);

        // Exact unrounded pLo and pHi bracket boundary prices must NOT throw PRICE_OUT_OF_RANGE
        MathContext mc = NumericPolicy.DEFAULT.mathContext();
        BigDecimal exactPLo = BigDecimal.valueOf(100)
                .multiply(com.yubi.bondengine.domain.pricing.ExactKernel.INSTANCE
                        .evaluate(rem, NumericPolicy.DEFAULT.yLo(), mc).dirtyValue(), mc)
                .divide(out, mc);
        BigDecimal exactPHi = BigDecimal.valueOf(100)
                .multiply(com.yubi.bondengine.domain.pricing.ExactKernel.INSTANCE
                        .evaluate(rem, NumericPolicy.DEFAULT.yHi(), mc).dirtyValue(), mc)
                .divide(out, mc);
        OracleResult solvedAtExactPLo = new DualSolverOracle()
                .solve(rem, out, exactPLo, NumericPolicy.DEFAULT.yLo(), NumericPolicy.DEFAULT, OracleMode.OFF, null)
                .oracleResult();
        assertThat(solvedAtExactPLo.yield()).isCloseTo(NumericPolicy.DEFAULT.yLo(), org.assertj.core.data.Offset.offset(new BigDecimal("1e-8")));
        OracleResult solvedAtExactPHi = new DualSolverOracle()
                .solve(rem, out, exactPHi, NumericPolicy.DEFAULT.yHi(), NumericPolicy.DEFAULT, OracleMode.OFF, null)
                .oracleResult();
        assertThat(solvedAtExactPHi.yield()).isCloseTo(NumericPolicy.DEFAULT.yHi(), org.assertj.core.data.Offset.offset(new BigDecimal("1e-8")));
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
