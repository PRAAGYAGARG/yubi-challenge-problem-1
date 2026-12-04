package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.HolidayCalendar;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RiskMetrics;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleResult;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Pure domain pricing facade orchestrating schedule, kernels, accrual, risk, solvers, and curve pricing (Section 6.5-6.8, 13.4).
 */
public final class PricingEngine {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO_BOND_INITIAL_GUESS = new BigDecimal("0.05");
    private static final DualSolverOracle DEFAULT_ORACLE = new DualSolverOracle();

    private PricingEngine() {
    }

    public static PricingOutcome price(PricingRequest request, CalendarRegistry calendars) {
        Schedule schedule = ScheduleGenerator.generate(request.termSheet(), calendars);
        return price(request, schedule, DEFAULT_ORACLE, null);
    }

    public static PricingOutcome price(PricingRequest request, HolidayCalendar calendar) {
        Schedule schedule = ScheduleGenerator.generate(request.termSheet(), calendar);
        return price(request, schedule, DEFAULT_ORACLE, null);
    }

    public static PricingOutcome price(PricingRequest request, Schedule schedule) {
        return price(request, schedule, DEFAULT_ORACLE, null);
    }

    public static PricingOutcome price(
            PricingRequest request,
            Schedule schedule,
            DualSolverOracle oracle,
            String inputHashHex) {
        TermSheet ts = request.termSheet();
        NumericPolicy policy = request.numericPolicy();
        MathContext mc = policy.mathContext();
        Remaining remaining = Remaining.compute(
                ts, schedule, request.settlementDate(), request.compoundingFrequency(), mc);
        BigDecimal outstanding = Accrual.outstandingAtSettlement(ts, request.settlementDate(), mc);
        BigDecimal aiPer100 = Accrual.accruedInterestPer100(
                ts, remaining, request.settlementDate(), outstanding, mc);

        if (request.mode() == PricingMode.YIELD) {
            if (request.yield() == null) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR, "yield is required in YIELD mode", "pricing.yield");
            }
            Kernel kernel = policy.tier() == Tier.FAST ? FastKernel.INSTANCE : ExactKernel.INSTANCE;
            Kernel.Evaluation eval = kernel.evaluate(remaining, request.yield(), mc);
            BigDecimal dirtyPriceRaw = HUNDRED.multiply(eval.dirtyValue(), mc).divide(outstanding, mc);
            BigDecimal cleanPriceRaw = dirtyPriceRaw.subtract(aiPer100, mc);
            RiskMetrics riskRaw = RiskCalculator.compute(
                    dirtyPriceRaw, eval.dPdyRaw(), eval.d2Pdy2Raw(),
                    outstanding, request.yield(), remaining.compoundingFrequency(), mc);

            PricingResult result = new PricingResult(
                    request.settlementDate(),
                    policy.tier(),
                    remaining.compoundingFrequency(),
                    outstanding,
                    round(request.yield(), policy.yieldScale(), policy.rounding()),
                    round(cleanPriceRaw, policy.priceScale(), policy.rounding()),
                    round(dirtyPriceRaw, policy.priceScale(), policy.rounding()),
                    round(aiPer100, policy.priceScale(), policy.rounding()),
                    roundRisk(riskRaw, policy.riskScale(), policy.rounding()),
                    null,
                    request.includeCashflows() ? schedule.periods() : null);
            return new PricingOutcome(schedule, remaining, eval, null, result);
        }

        if (request.mode() == PricingMode.CLEAN_PRICE || request.mode() == PricingMode.DIRTY_PRICE) {
            BigDecimal targetDirty = resolveTargetDirty(request, aiPer100, mc);
            BigDecimal guess = ts.type() == InstrumentType.ZERO
                    ? ZERO_BOND_INITIAL_GUESS
                    : remaining.currentPeriod().rate();
            DualSolverOracle.OracleOutcome oracleOutcome = oracle.solve(
                    remaining, outstanding, targetDirty, guess, policy, request.oracleMode(), inputHashHex);
            OracleResult oracleRes = oracleOutcome.oracleResult();
            Kernel.Evaluation eval = oracleOutcome.evaluation();

            BigDecimal dirtyPriceRaw = HUNDRED.multiply(eval.dirtyValue(), mc).divide(outstanding, mc);
            BigDecimal cleanPriceRaw = dirtyPriceRaw.subtract(aiPer100, mc);
            RiskMetrics riskRaw = RiskCalculator.compute(
                    dirtyPriceRaw, eval.dPdyRaw(), eval.d2Pdy2Raw(),
                    outstanding, oracleRes.yield(), remaining.compoundingFrequency(), mc);

            PricingResult.SolverSummary solverSummary = new PricingResult.SolverSummary(
                    oracleRes.verdict(),
                    oracleRes.yield(),
                    oracleRes.residual(),
                    oracleRes.tier());

            PricingResult result = new PricingResult(
                    request.settlementDate(),
                    policy.tier(),
                    remaining.compoundingFrequency(),
                    outstanding,
                    oracleRes.yield(),
                    round(cleanPriceRaw, policy.priceScale(), policy.rounding()),
                    round(dirtyPriceRaw, policy.priceScale(), policy.rounding()),
                    round(aiPer100, policy.priceScale(), policy.rounding()),
                    roundRisk(riskRaw, policy.riskScale(), policy.rounding()),
                    solverSummary,
                    request.includeCashflows() ? schedule.periods() : null);
            return new PricingOutcome(schedule, remaining, eval, oracleRes, result);
        }

        if (request.embeddedCurve() == null) {
            throw new DomainException(
                    ErrorCode.CURVE_NOT_FOUND, "Curve is required in CURVE mode", "pricing.curveId");
        }
        Kernel.Evaluation eval = CurvePricer.evaluate(
                remaining, request.settlementDate(), request.embeddedCurve(), request.spreadBps(), mc);
        BigDecimal dirtyPriceRaw = HUNDRED.multiply(eval.dirtyValue(), mc).divide(outstanding, mc);
        BigDecimal cleanPriceRaw = dirtyPriceRaw.subtract(aiPer100, mc);

        PricingResult result = new PricingResult(
                request.settlementDate(),
                policy.tier(),
                remaining.compoundingFrequency(),
                outstanding,
                null,
                round(cleanPriceRaw, policy.priceScale(), policy.rounding()),
                round(dirtyPriceRaw, policy.priceScale(), policy.rounding()),
                round(aiPer100, policy.priceScale(), policy.rounding()),
                null,
                null,
                request.includeCashflows() ? schedule.periods() : null);
        return new PricingOutcome(schedule, remaining, eval, null, result);
    }

    private static BigDecimal resolveTargetDirty(
            PricingRequest request, BigDecimal aiPer100, MathContext mc) {
        if (request.mode() == PricingMode.CLEAN_PRICE) {
            if (request.cleanPrice() == null) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR, "cleanPrice is required in CLEAN_PRICE mode", "pricing.cleanPrice");
            }
            return request.cleanPrice().add(aiPer100, mc);
        }
        if (request.dirtyPrice() == null) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR, "dirtyPrice is required in DIRTY_PRICE mode", "pricing.dirtyPrice");
        }
        return request.dirtyPrice();
    }

    private static RiskMetrics roundRisk(RiskMetrics risk, int scale, RoundingMode mode) {
        return new RiskMetrics(
                round(risk.modifiedDuration(), scale, mode),
                round(risk.macaulayDuration(), scale, mode),
                round(risk.convexity(), scale, mode),
                round(risk.dv01(), scale, mode));
    }

    private static BigDecimal round(BigDecimal value, int scale, RoundingMode mode) {
        return value.setScale(scale, mode);
    }

    public record PricingOutcome(
            Schedule schedule,
            Remaining remaining,
            Kernel.Evaluation evaluation,
            OracleResult oracleResult,
            PricingResult result) {
    }
}
