package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.HolidayCalendar;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RiskMetrics;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure domain pricing facade orchestrating schedule, kernels, accrual, risk, and curve pricing (Section 6.5-6.8, 13.4).
 */
public final class PricingEngine {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PricingEngine() {
    }

    public static PricingOutcome price(PricingRequest request, CalendarRegistry calendars) {
        Schedule schedule = ScheduleGenerator.generate(request.termSheet(), calendars);
        return price(request, schedule);
    }

    public static PricingOutcome price(PricingRequest request, HolidayCalendar calendar) {
        Schedule schedule = ScheduleGenerator.generate(request.termSheet(), calendar);
        return price(request, schedule);
    }

    public static PricingOutcome price(PricingRequest request, Schedule schedule) {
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
                    request.includeCashflows() ? schedule.periods() : null);
            return new PricingOutcome(schedule, remaining, eval, result);
        }

        if (request.mode() == PricingMode.CURVE) {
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
                    request.includeCashflows() ? schedule.periods() : null);
            return new PricingOutcome(schedule, remaining, eval, result);
        }

        throw new DomainException(
                ErrorCode.UNSUPPORTED_COMBINATION,
                "Pricing mode " + request.mode() + " requires solver (Phase P3)",
                "pricing.mode");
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
            PricingResult result) {
    }
}
