package com.yubi.bondengine.adapter.in.cli;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Executes mathematical invariant and dual-solver oracle audit across a generated portfolio (Section 15.2, 15.5).
 */
public final class InvariantAudit {

    private static final BigDecimal ROUND_TRIP_TOL = new BigDecimal("1e-10");
    private static final BigDecimal INV_TOL = new BigDecimal("1e-8");
    private static final BigDecimal FINITE_DIFF_SHIFT = new BigDecimal("0.0001");

    private InvariantAudit() {
    }

    public static AuditReport audit(List<PricingRequest> portfolio, CalendarRegistry calendars) {
        int inv03Fail = 0;
        int inv04Fail = 0;
        int inv05Fail = 0;
        int inv06Fail = 0;
        int inv07Fail = 0;
        int inv08Fail = 0;
        int inv11Fail = 0;

        int agreed = 0;
        int brentUsed = 0;
        int diverged = 0;
        int bothFailed = 0;

        double maxRoundTrip = 0.0;
        double[] roundTripErrors = new double[portfolio.size()];
        List<PricingTrace> traces = new ArrayList<>(portfolio.size());

        for (int i = 0; i < portfolio.size(); i++) {
            PricingRequest req = portfolio.get(i);
            Schedule sched = ScheduleGenerator.generate(req.termSheet(), calendars);
            PricingEngine.PricingOutcome forward = PricingEngine.price(req, sched);
            PricingResult res = forward.result();
            traces.add(TraceBuilder.build(req, forward));

            // INV-03: dirty >= clean, AI >= 0, dirty - clean == AI
            if (res.dirtyPrice().compareTo(res.cleanPrice()) < 0
                    || res.accruedInterest().compareTo(BigDecimal.ZERO) < 0
                    || res.dirtyPrice().subtract(res.cleanPrice()).subtract(res.accruedInterest()).abs().compareTo(INV_TOL) > 0) {
                inv03Fail++;
            }

            // INV-04 & Oracle verdict audit: round-trip CLEAN_PRICE -> YIELD with ALWAYS oracle
            PricingRequest invReq = PricingRequest.forCleanPrice(
                    req.termSheet(),
                    req.settlementDate(),
                    req.compoundingFrequency(),
                    res.cleanPrice(),
                    req.numericPolicy(),
                    OracleMode.ALWAYS);
            PricingEngine.PricingOutcome invOut = PricingEngine.price(invReq, sched);
            OracleResult oracle = invOut.oracleResult();
            switch (oracle.verdict()) {
                case AGREE -> agreed++;
                case NEWTON_FAILED_BRENT_USED -> brentUsed++;
                case DIVERGED -> diverged++;
                case BOTH_FAILED -> bothFailed++;
                case SKIPPED -> {
                }
            }
            double rtErr = invOut.result().yield().subtract(req.yield()).abs().doubleValue();
            roundTripErrors[i] = rtErr;
            maxRoundTrip = Math.max(maxRoundTrip, rtErr);
            if (invOut.result().yield().subtract(req.yield()).abs().compareTo(ROUND_TRIP_TOL) > 0) {
                inv04Fail++;
            }

            // INV-05: ModDur == MacDur / (1 + y/m)
            BigDecimal m = BigDecimal.valueOf(req.compoundingFrequency().periodsPerYear());
            BigDecimal onePlusYOverM = BigDecimal.ONE.add(req.yield().divide(m, 16, RoundingMode.HALF_EVEN));
            BigDecimal expectedMod = res.risk().macaulayDuration().divide(onePlusYOverM, 10, RoundingMode.HALF_EVEN);
            if (res.risk().modifiedDuration().subtract(expectedMod).abs().compareTo(new BigDecimal("1e-7")) > 0) {
                inv05Fail++;
            }

            // INV-06: strictly decreasing dirty price in yield
            PricingResult higherYieldRes = PricingEngine.price(
                    PricingRequest.forYield(req.termSheet(), req.settlementDate(),
                            req.compoundingFrequency(), req.yield().add(new BigDecimal("0.005")), req.numericPolicy()),
                    sched).result();
            if (higherYieldRes.dirtyPrice().compareTo(res.dirtyPrice()) >= 0) {
                inv06Fail++;
            }

            // INV-07: Par identity check on unadjusted 30/360 or ICMA regular FIXED coupon bonds at issue date
            if (req.termSheet().type() == InstrumentType.FIXED
                    && req.termSheet().stubRule() == com.yubi.bondengine.domain.model.StubRule.NONE
                    && req.termSheet().businessDayConvention() == com.yubi.bondengine.domain.calendar.BusinessDayConvention.UNADJUSTED
                    && (req.termSheet().dayCount() == com.yubi.bondengine.domain.daycount.DayCountConvention.THIRTY_360_US
                        || req.termSheet().dayCount() == com.yubi.bondengine.domain.daycount.DayCountConvention.THIRTY_E_360
                        || req.termSheet().dayCount() == com.yubi.bondengine.domain.daycount.DayCountConvention.ACT_ACT_ICMA)
                    && req.termSheet().redemptionPercent().compareTo(BigDecimal.valueOf(100)) == 0
                    && req.compoundingFrequency() == req.termSheet().couponFrequency()) {
                BigDecimal couponRate = req.termSheet().couponRates().get(0).rate();
                PricingResult parRes = PricingEngine.price(
                        PricingRequest.forYield(req.termSheet(), req.termSheet().issueDate(),
                                req.compoundingFrequency(), couponRate, req.numericPolicy()),
                        sched).result();
                if (parRes.cleanPrice().subtract(BigDecimal.valueOf(100)).abs().compareTo(ROUND_TRIP_TOL) > 0) {
                    inv07Fail++;
                }
            }

            // INV-08: Analytical DV01 vs symmetric 1bp finite difference
            PricingResult down = PricingEngine.price(
                    PricingRequest.forYield(req.termSheet(), req.settlementDate(),
                            req.compoundingFrequency(), req.yield().subtract(FINITE_DIFF_SHIFT), req.numericPolicy()),
                    sched).result();
            PricingResult up = PricingEngine.price(
                    PricingRequest.forYield(req.termSheet(), req.settlementDate(),
                            req.compoundingFrequency(), req.yield().add(FINITE_DIFF_SHIFT), req.numericPolicy()),
                    sched).result();
            BigDecimal fdDv01 = down.dirtyPrice().subtract(up.dirtyPrice()).divide(BigDecimal.valueOf(2), 12, RoundingMode.HALF_EVEN);
            BigDecimal dv01Tol = req.termSheet().faceValue().multiply(new BigDecimal("1e-5"));
            if (res.risk().dv01().subtract(fdDv01).abs().compareTo(dv01Tol) > 0) {
                inv08Fail++;
            }

            // INV-11: Remaining flows have accrualEnd strictly after settlement & positive DFs
            for (CouponPeriod cp : forward.remaining().flows()) {
                if (!cp.accrualEnd().isAfter(req.settlementDate())) {
                    inv11Fail++;
                    break;
                }
            }
            for (BigDecimal df : forward.evaluation().discountFactors()) {
                if (df.compareTo(BigDecimal.ZERO) <= 0) {
                    inv11Fail++;
                    break;
                }
            }
        }

        Arrays.sort(roundTripErrors);
        int p99Idx = Math.max(0, Math.min(roundTripErrors.length - 1, (int) Math.ceil(roundTripErrors.length * 0.99) - 1));
        double p99RoundTrip = roundTripErrors.length == 0 ? 0.0 : roundTripErrors[p99Idx];

        return new AuditReport(
                portfolio.size(),
                inv03Fail, inv04Fail, inv05Fail, inv06Fail, inv07Fail, inv08Fail, inv11Fail,
                agreed, brentUsed, diverged, bothFailed,
                maxRoundTrip, p99RoundTrip,
                traces);
    }

    public record AuditReport(
            int casesChecked,
            int inv03Failures,
            int inv04Failures,
            int inv05Failures,
            int inv06Failures,
            int inv07Failures,
            int inv08Failures,
            int inv11Failures,
            int oracleAgreed,
            int oracleBrentUsed,
            int oracleDiverged,
            int oracleBothFailed,
            double maxRoundTripError,
            double p99RoundTripError,
            List<PricingTrace> traces) {

        public int totalInvariantViolations() {
            return inv03Failures + inv04Failures + inv05Failures + inv06Failures
                    + inv07Failures + inv08Failures + inv11Failures;
        }
    }
}
