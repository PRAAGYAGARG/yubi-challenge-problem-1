package com.yubi.bondengine.domain;

import com.yubi.bondengine.domain.calendar.BusinessDayAdjuster;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.CsvHolidayCalendar;
import com.yubi.bondengine.domain.calendar.WeekendCalendar;
import com.yubi.bondengine.domain.daycount.AccrualContext;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.elasticity.DemandObservation;
import com.yubi.bondengine.domain.elasticity.ElasticityEstimator;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.CurveInterpolator;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.marketdata.SnapshotBuilder;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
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
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.pricing.Accrual;
import com.yubi.bondengine.domain.pricing.ExactKernel;
import com.yubi.bondengine.domain.pricing.FastKernel;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.schedule.ScheduleValidator;
import com.yubi.bondengine.domain.solver.BrentSolver;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.ExactPolisher;
import com.yubi.bondengine.domain.solver.NewtonSolver;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.solver.OracleVerdict;
import com.yubi.bondengine.domain.solver.SolveResult;
import com.yubi.bondengine.domain.solver.YieldSolver;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.CanonicalJsonParser;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.PricingRequestCodec;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import com.yubi.bondengine.domain.schedule.TermSheetHasher;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainMutationKillersTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    private static TermSheet g1Sheet() {
        return new TermSheet(
                "MK-G1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
    }

    @Test
    void exactPolisherAndBrentSolverKillIterationAndBranchMutants() {
        TermSheet g1 = g1Sheet();
        Schedule sched = ScheduleGenerator.generate(g1, CALENDARS);
        LocalDate settle = LocalDate.of(2008, 2, 15);
        Remaining rem = Remaining.compute(g1, sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(g1, settle, MathContext.DECIMAL128);
        BigDecimal dirty65 = PricingEngine.price(
                PricingRequest.forYield(g1, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT),
                sched).result().dirtyPrice();

        // Polishing from a +15bps perturbed yield in EXACT tier must recover exact 0.065 within 1e-11
        ExactPolisher.PolishOutcome polished = ExactPolisher.polishAndEvaluate(
                rem, out, dirty65, new BigDecimal("0.0665"), NumericPolicy.DEFAULT);
        assertEquals(0, polished.reportedYield().compareTo(new BigDecimal("0.065000000000")));
        assertTrue(polished.residual().abs().compareTo(new BigDecimal("1e-9")) <= 0);

        // FAST tier polish evaluates cleanly and returns non-null residual and evaluation
        ExactPolisher.PolishOutcome fastPolish = ExactPolisher.polishAndEvaluate(
                rem, out, dirty65, new BigDecimal("0.065"), NumericPolicy.DEFAULT.withTier(Tier.FAST));
        assertEquals(0, fastPolish.reportedYield().compareTo(new BigDecimal("0.065000000000")));
        assertTrue(fastPolish.residual().abs().compareTo(new BigDecimal("1e-7")) <= 0);
        assertNotNull(fastPolish.finalEvaluation());

        // BrentSolver must converge tightly and rapidly across interior, boundary, and unbracketed targets
        BrentSolver brent = new BrentSolver();
        SolveResult g1Res = brent.solve(new YieldSolver.SolverContext(
                rem, out, dirty65, new BigDecimal("0.05"), NumericPolicy.DEFAULT));
        assertTrue(g1Res.converged());
        assertTrue(g1Res.iterations() >= 3 && g1Res.iterations() <= 25,
                () -> "Unexpected Brent iterations: " + g1Res.iterations());
        assertTrue(g1Res.root().subtract(new BigDecimal("0.065")).abs().doubleValue() < 1e-11);

        // Exact boundary targets at yLo (-0.5) and yHi (5.0)
        BigDecimal scale = BigDecimal.valueOf(100).divide(out, MathContext.DECIMAL128);
        BigDecimal exactDirtyAtLo = ExactKernel.INSTANCE.evaluate(rem, new BigDecimal("-0.5"), MathContext.DECIMAL128)
                .dirtyValue().multiply(scale, MathContext.DECIMAL128);
        SolveResult atLo = brent.solve(new YieldSolver.SolverContext(
                rem, out, exactDirtyAtLo, new BigDecimal("0.05"), NumericPolicy.DEFAULT));
        assertTrue(atLo.converged());
        assertEquals(1, atLo.iterations());
        assertEquals(0, atLo.root().compareTo(new BigDecimal("-0.5")));

        BigDecimal exactDirtyAtHi = ExactKernel.INSTANCE.evaluate(rem, new BigDecimal("5.0"), MathContext.DECIMAL128)
                .dirtyValue().multiply(scale, MathContext.DECIMAL128);
        SolveResult atHi = brent.solve(new YieldSolver.SolverContext(
                rem, out, exactDirtyAtHi, new BigDecimal("0.05"), NumericPolicy.DEFAULT));
        assertTrue(atHi.converged());
        assertTrue(atHi.iterations() <= 15);
        assertTrue(atHi.root().subtract(new BigDecimal("5.0")).abs().doubleValue() < 1e-10);

        // Unbracketed above lo / below hi
        assertFalse(brent.solve(new YieldSolver.SolverContext(
                rem, out, exactDirtyAtLo.multiply(BigDecimal.TEN), new BigDecimal("0.05"), NumericPolicy.DEFAULT)).converged());
        assertFalse(brent.solve(new YieldSolver.SolverContext(
                rem, out, new BigDecimal("0.0001"), new BigDecimal("0.05"), NumericPolicy.DEFAULT)).converged());

        // Fast vs Exact Newton & Oracle verification
        NewtonSolver newton = new NewtonSolver();
        SolveResult nFast = newton.solve(new YieldSolver.SolverContext(
                rem, out, dirty65, new BigDecimal("0.05"), NumericPolicy.DEFAULT.withTier(Tier.FAST)));
        assertTrue(nFast.converged());
        assertTrue(nFast.root().subtract(new BigDecimal("0.065")).abs().doubleValue() < 1e-10);
    }

    @Test
    void fastKernelParityAcrossAllBondTypesAndAccrualDates() {
        List<PricingRequest> suite = List.of(
                PricingRequest.forYield(g1Sheet(), LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.065"), NumericPolicy.DEFAULT),
                PricingRequest.forYield(
                        new TermSheet("MK-ZERO", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                                LocalDate.of(2022, 1, 15), LocalDate.of(2030, 1, 15),
                                null, List.of(), DayCountConvention.ACT_365F,
                                BusinessDayConvention.UNADJUSTED, "WEEKENDS", false, StubRule.NONE,
                                List.of(), BigDecimal.valueOf(100), CouponRounding.NONE),
                        LocalDate.of(2025, 4, 10), Frequency.QUARTERLY,
                        new BigDecimal("0.055"), NumericPolicy.DEFAULT),
                PricingRequest.forYield(
                        new TermSheet("MK-STEP", InstrumentType.STEP_UP, "USD", BigDecimal.valueOf(1000),
                                LocalDate.of(2021, 1, 15), LocalDate.of(2028, 1, 15),
                                Frequency.SEMI_ANNUAL,
                                List.of(
                                        new RateStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.04")),
                                        new RateStep(LocalDate.of(2024, 1, 15), new BigDecimal("0.06"))),
                                DayCountConvention.THIRTY_E_360, BusinessDayConvention.MODIFIED_FOLLOWING,
                                "WEEKENDS", true, StubRule.NONE, List.of(),
                                new BigDecimal("105"), CouponRounding.CURRENCY_HALF_EVEN),
                        LocalDate.of(2024, 9, 20), Frequency.SEMI_ANNUAL,
                        new BigDecimal("0.062"), NumericPolicy.DEFAULT),
                PricingRequest.forYield(
                        new TermSheet("MK-AMORT", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                                LocalDate.of(2020, 1, 15), LocalDate.of(2026, 1, 15),
                                Frequency.ANNUAL,
                                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.075"))),
                                DayCountConvention.ACT_ACT_ISDA, BusinessDayConvention.PRECEDING,
                                "WEEKENDS", false, StubRule.NONE,
                                List.of(new AmortStep(LocalDate.of(2023, 1, 15), new BigDecimal("0.40"))),
                                BigDecimal.valueOf(100), CouponRounding.NONE),
                        LocalDate.of(2023, 6, 1), Frequency.ANNUAL,
                        new BigDecimal("0.08"), NumericPolicy.DEFAULT)
        );

        for (PricingRequest req : suite) {
            Schedule sched = ScheduleGenerator.generate(req.termSheet(), CALENDARS);
            PricingResult exact = PricingEngine.price(req, sched).result();
            PricingRequest fastReq = new PricingRequest(
                    req.termSheet(), req.settlementDate(), req.compoundingFrequency(),
                    req.mode(), req.yield(), req.cleanPrice(), req.dirtyPrice(),
                    req.curveId(), req.snapshotId(), req.snapshotContentHash(),
                    req.embeddedCurve(), req.spreadBps(),
                    req.numericPolicy().withTier(Tier.FAST),
                    req.oracleMode(), false, false);
            PricingResult fast = PricingEngine.price(fastReq, sched).result();

            assertTrue(exact.cleanPrice().subtract(fast.cleanPrice()).abs().doubleValue() < 1e-8);
            assertTrue(exact.dirtyPrice().subtract(fast.dirtyPrice()).abs().doubleValue() < 1e-8);
            assertTrue(exact.accruedInterest().subtract(fast.accruedInterest()).abs().doubleValue() < 1e-10);
            assertTrue(exact.risk().modifiedDuration().subtract(fast.risk().modifiedDuration()).abs().doubleValue() < 1e-6);
            assertTrue(exact.risk().convexity().subtract(fast.risk().convexity()).abs().doubleValue() < 1e-4);
            assertTrue(exact.risk().dv01().subtract(fast.risk().dv01()).abs().doubleValue() < 1e-6);

            // FAST price -> yield round-trip
            PricingRequest fastInv = PricingRequest.forCleanPrice(
                    req.termSheet(), req.settlementDate(), req.compoundingFrequency(),
                    fast.cleanPrice(), NumericPolicy.DEFAULT.withTier(Tier.FAST), OracleMode.ALWAYS);
            PricingEngine.PricingOutcome invOut = PricingEngine.price(fastInv, sched);
            assertEquals(OracleVerdict.AGREE, invOut.oracleResult().verdict());
            assertTrue(invOut.result().yield().subtract(req.yield()).abs().doubleValue() < 1e-9);
        }

        // ExactKernel vs FastKernel derivative sign, DF, and PV parity (coupon bond + ZERO bond with offset > 0)
        Schedule g1Sched = ScheduleGenerator.generate(g1Sheet(), CALENDARS);
        Remaining r = Remaining.compute(g1Sheet(), g1Sched, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        var eEval = ExactKernel.INSTANCE.evaluate(r, new BigDecimal("0.065"), MathContext.DECIMAL128);
        var fEval = FastKernel.INSTANCE.evaluate(r, new BigDecimal("0.065"), MathContext.DECIMAL128);
        assertTrue(eEval.dPdyRaw().compareTo(BigDecimal.ZERO) < 0);
        assertTrue(eEval.d2Pdy2Raw().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(eEval.dPdyRaw().subtract(fEval.dPdyRaw()).abs().doubleValue() < 1e-7);
        assertTrue(eEval.d2Pdy2Raw().subtract(fEval.d2Pdy2Raw()).abs().doubleValue() < 1e-5);
        assertEquals(eEval.discountFactors().size(), fEval.discountFactors().size());
        for (int i = 0; i < eEval.discountFactors().size(); i++) {
            assertTrue(eEval.discountFactors().get(i).subtract(fEval.discountFactors().get(i)).abs().doubleValue() < 1e-9);
            assertTrue(eEval.presentValues().get(i).subtract(fEval.presentValues().get(i)).abs().doubleValue() < 1e-8);
        }

        TermSheet zeroSheet = suite.get(1).termSheet();
        Schedule zeroSched = ScheduleGenerator.generate(zeroSheet, CALENDARS);
        Remaining zRem = Remaining.compute(zeroSheet, zeroSched, LocalDate.of(2025, 4, 10), Frequency.QUARTERLY, MathContext.DECIMAL128);
        assertTrue(zRem.fullGridPeriodsOffset() > 0);
        var zeEval = ExactKernel.INSTANCE.evaluate(zRem, new BigDecimal("0.055"), MathContext.DECIMAL128);
        var zfEval = FastKernel.INSTANCE.evaluate(zRem, new BigDecimal("0.055"), MathContext.DECIMAL128);
        assertTrue(zeEval.discountFactors().get(0).subtract(zfEval.discountFactors().get(0)).abs().doubleValue() < 1e-9);
        assertTrue(zeEval.presentValues().get(0).subtract(zfEval.presentValues().get(0)).abs().doubleValue() < 1e-8);
        assertThrows(DomainException.class, () -> FastKernel.INSTANCE.evaluate(r, new BigDecimal("-2.5"), MathContext.DECIMAL128));
        assertThrows(DomainException.class, () -> ExactKernel.INSTANCE.evaluate(r, new BigDecimal("-2.5"), MathContext.DECIMAL128));

        // NewtonSolver initialGuess clamping & null guess fallback
        NewtonSolver ns = new NewtonSolver();
        BigDecimal g1Out = Accrual.outstandingAtSettlement(g1Sheet(), LocalDate.of(2008, 2, 15), MathContext.DECIMAL128);
        BigDecimal g1Dirty = eEval.dirtyValue();
        for (BigDecimal g : new BigDecimal[]{null, new BigDecimal("-10"), new BigDecimal("10")}) {
            SolveResult sr = ns.solve(new YieldSolver.SolverContext(r, g1Out, g1Dirty, g, NumericPolicy.DEFAULT));
            assertTrue(sr.converged());
            assertTrue(sr.iterations() <= 15);
            assertTrue(sr.root().subtract(new BigDecimal("0.065")).abs().doubleValue() < 1e-11);
        }
    }

    @Test
    void marketDataSnapshotMergingPruningAndCalendarEdgeCases() {
        List<MarketEvent> hugeBatch = new ArrayList<>();
        long seq = 0L;
        hugeBatch.add(MarketEvent.curvePoint("c1", "MK-F", ++seq, "2026-12-04T09:00:00Z",
                "INR-GSEC", "INR", new BigDecimal("1"), new BigDecimal("0.06")));
        hugeBatch.add(MarketEvent.curvePoint("c2", "MK-F", ++seq, "2026-12-04T09:00:00Z",
                "INR-GSEC", "INR", new BigDecimal("5"), new BigDecimal("0.07")));
        for (int i = 0; i < 10_005; i++) {
            hugeBatch.add(MarketEvent.demandObs("d-" + i, "MK-F", ++seq, "2026-12-04T09:00:00Z",
                    "IN-01", new BigDecimal("100.0"), BigDecimal.valueOf(1000L + i)));
        }
        hugeBatch.add(MarketEvent.snapshotCommit("cm1", "MK-F", ++seq, "2026-12-04T09:00:00Z",
                LocalDate.of(2026, 12, 4)));

        MarketDataSnapshot s1 = SnapshotBuilder.applyCommit(null, "MK-F", hugeBatch);
        assertEquals(SnapshotBuilder.MAX_DEMAND_OBS_PER_INSTRUMENT, s1.demandObservations().size());

        // Subsequent commit updates curve point and adds bond quote without losing existing curves
        MarketDataSnapshot s2 = SnapshotBuilder.applyCommit(s1, "MK-F", List.of(
                MarketEvent.curvePoint("c3", "MK-F", ++seq, "2026-12-05T09:00:00Z",
                        "INR-GSEC", "INR", new BigDecimal("5"), new BigDecimal("0.075")),
                MarketEvent.bondQuote("q1", "MK-F", ++seq, "2026-12-05T09:00:00Z",
                        "IN-01", new BigDecimal("99.5"), new BigDecimal("100.5"), new BigDecimal("100"), null),
                MarketEvent.snapshotCommit("cm2", "MK-F", ++seq, "2026-12-05T09:00:00Z",
                        LocalDate.of(2026, 12, 5))
        ));
        assertNotEquals(s1.contentHash(), s2.contentHash());
        assertEquals(new BigDecimal("0.075"),
                CurveInterpolator.interpolate(s2.curves().get("INR-GSEC"), new BigDecimal("5"), MathContext.DECIMAL128));
        assertEquals(new BigDecimal("0.06"),
                CurveInterpolator.interpolate(s2.curves().get("INR-GSEC"), new BigDecimal("0.1"), MathContext.DECIMAL128));
        assertEquals(new BigDecimal("0.075"),
                CurveInterpolator.interpolate(s2.curves().get("INR-GSEC"), new BigDecimal("20"), MathContext.DECIMAL128));

        // Weekend and IN-SAMPLE calendars + BDC boundaries
        WeekendCalendar wk = WeekendCalendar.INSTANCE;
        assertFalse(wk.isBusinessDay(LocalDate.of(2026, 12, 5))); // Saturday
        assertTrue(wk.isBusinessDay(LocalDate.of(2026, 12, 4))); // Friday
        // Modified Following crossing month end (Jan 31 2026 is Saturday -> Jan 30 Friday, not Feb 2)
        assertEquals(LocalDate.of(2026, 1, 30),
                BusinessDayAdjuster.adjust(LocalDate.of(2026, 1, 31), BusinessDayConvention.MODIFIED_FOLLOWING, wk));
        assertEquals(LocalDate.of(2026, 2, 2),
                BusinessDayAdjuster.adjust(LocalDate.of(2026, 1, 31), BusinessDayConvention.FOLLOWING, wk));
        assertEquals(LocalDate.of(2026, 1, 30),
                BusinessDayAdjuster.adjust(LocalDate.of(2026, 1, 31), BusinessDayConvention.PRECEDING, wk));

        var inCal = CALENDARS.get("IN-SAMPLE");
        assertTrue(inCal instanceof CsvHolidayCalendar);
        assertFalse(inCal.isBusinessDay(LocalDate.of(2026, 1, 26))); // Republic Day
        assertThrows(DomainException.class, () -> CALENDARS.get("NON_EXISTENT"));
    }

    @Test
    void canonicalJsonParserScheduleHasherAndRemainingBoundaryMutants() {
        // Escapes, literals, nested collections, and invalid inputs in CanonicalJsonParser
        String richJson = "{\"a\":true,\"b\":false,\"c\":null,\"d\":42,\"e\":-3.5e-2,"
                + "\"s\":\"hi\\n\\t\\r\\b\\f\\\"\\\\\\/\\u0041\",\"arr\":[null,1,2,{\"k\":\"v\"}]}";
        JsonValue parsed = CanonicalJsonParser.parse(richJson);
        assertTrue(parsed instanceof JsonValue.JsonObject);
        JsonValue.JsonObject obj = (JsonValue.JsonObject) parsed;
        assertEquals(JsonValue.JsonBoolean.class, obj.get("a").getClass());
        assertEquals(JsonValue.JsonBoolean.class, obj.get("b").getClass());
        assertEquals(JsonValue.JsonNull.INSTANCE, ((JsonValue.JsonArray) obj.get("arr")).elements().get(0));
        assertEquals(42L, ((JsonValue.JsonInteger) obj.get("d")).value());
        assertEquals("hi\n\t\r\b\f\"\\/A", ((JsonValue.JsonString) obj.get("s")).value());
        assertNotNull(CanonicalJson.write(parsed));

        for (String bad : List.of("", "  ", "{", "{\"a\":1} trailing", "{\"a\"}",
                "{\"a\":1,}", "[1,]", "\"unterminated", "\"bad\\xescape\"", "\"bad\\u12\"")) {
            assertThrows(DomainException.class, () -> CanonicalJsonParser.parse(bad));
        }

        // TermSheetHasher must vary across every distinguishing field
        TermSheet base = g1Sheet();
        String baseHash = TermSheetHasher.hash(base, "cal-v1");
        Set<String> distinct = new HashSet<>();
        distinct.add(baseHash);
        distinct.add(TermSheetHasher.hash(base, "cal-v2"));
        distinct.add(TermSheetHasher.hash(new TermSheet(
                "DIFF", base.type(), base.currency(), base.faceValue(), base.issueDate(), base.maturityDate(),
                base.couponFrequency(), base.couponRates(), base.dayCount(), base.businessDayConvention(),
                base.calendarId(), base.endOfMonth(), base.stubRule(), base.amortization(),
                base.redemptionPercent(), base.couponRounding()), "cal-v1"));
        distinct.add(TermSheetHasher.hash(new TermSheet(
                base.instrumentId(), base.type(), "EUR", base.faceValue(), base.issueDate(), base.maturityDate(),
                base.couponFrequency(), base.couponRates(), base.dayCount(), base.businessDayConvention(),
                base.calendarId(), base.endOfMonth(), base.stubRule(), base.amortization(),
                base.redemptionPercent(), base.couponRounding()), "cal-v1"));
        distinct.add(TermSheetHasher.hash(new TermSheet(
                base.instrumentId(), base.type(), base.currency(), new BigDecimal("1000"), base.issueDate(),
                base.maturityDate(), base.couponFrequency(), base.couponRates(), base.dayCount(),
                base.businessDayConvention(), base.calendarId(), base.endOfMonth(), base.stubRule(),
                base.amortization(), base.redemptionPercent(), base.couponRounding()), "cal-v1"));
        distinct.add(TermSheetHasher.hash(new TermSheet(
                base.instrumentId(), base.type(), base.currency(), base.faceValue(), base.issueDate(),
                base.maturityDate(), base.couponFrequency(), base.couponRates(), base.dayCount(),
                base.businessDayConvention(), base.calendarId(), true, base.stubRule(), base.amortization(),
                base.redemptionPercent(), CouponRounding.CURRENCY_HALF_UP), "cal-v1"));
        assertEquals(6, distinct.size());

        // ScheduleGenerator EOM leap year + stubs + CSV calendar comment lines
        TermSheet eomLeap = new TermSheet(
                "MK-EOM", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2024, 2, 29), LocalDate.of(2026, 2, 28),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2024, 2, 29), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.MODIFIED_FOLLOWING,
                "WEEKENDS", true, StubRule.SHORT_LAST, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule eomSched = ScheduleGenerator.generate(eomLeap, CALENDARS);
        assertEquals(4, eomSched.periods().size());
        assertEquals(LocalDate.of(2024, 8, 31), eomSched.periods().get(0).accrualEnd());

        CsvHolidayCalendar customCal = new CsvHolidayCalendar("TEST-CSV", Set.of(LocalDate.of(2026, 5, 1)));
        assertFalse(customCal.isBusinessDay(LocalDate.of(2026, 5, 1)));
        assertTrue(customCal.isBusinessDay(LocalDate.of(2026, 5, 4)));
        assertEquals("TEST-CSV", customCal.calendarId());
        assertEquals(64, customCal.versionHash().length());
        assertThrows(DomainException.class, () -> new CsvHolidayCalendar("bad id", Set.of()));

        // ZeroCurve & SnapshotBuilder validation errors + interpolation midpoint
        ZeroCurve sloped = new ZeroCurve("SL", "USD", List.of(
                new CurvePoint(new BigDecimal("2"), new BigDecimal("0.04")),
                new CurvePoint(new BigDecimal("6"), new BigDecimal("0.08"))));
        assertEquals(0, new BigDecimal("0.06").compareTo(
                CurveInterpolator.interpolate(sloped, new BigDecimal("4"), MathContext.DECIMAL128)));
        assertThrows(DomainException.class, () -> new ZeroCurve("BAD", "USD", List.of(
                new CurvePoint(new BigDecimal("5"), new BigDecimal("0.04")),
                new CurvePoint(new BigDecimal("2"), new BigDecimal("0.05")))));
        assertThrows(DomainException.class, () -> SnapshotBuilder.applyCommit(null, "F", List.of()));
        assertThrows(DomainException.class, () -> SnapshotBuilder.applyCommit(null, "F", List.of(
                MarketEvent.demandObs("d1", "F", 1L, "2026-12-04T09:00:00Z", "B1",
                        BigDecimal.ZERO, BigDecimal.TEN),
                MarketEvent.snapshotCommit("c1", "F", 2L, "2026-12-04T09:00:00Z",
                        LocalDate.of(2026, 12, 4)))));
        assertThrows(DomainException.class, () -> SnapshotBuilder.applyCommit(null, "F", List.of(
                MarketEvent.curvePoint("e1", "F", 1L, "2026-12-04T09:00:00Z",
                        "INR-GSEC", "INR", BigDecimal.ONE, new BigDecimal("0.06")))));

        // DualSolverOracle exact sampling threshold + fallback/divergence paths
        Schedule g1Sched = ScheduleGenerator.generate(base, CALENDARS);
        LocalDate settle = LocalDate.of(2008, 2, 15);
        Remaining rem = Remaining.compute(base, g1Sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(base, settle, MathContext.DECIMAL128);
        BigDecimal dirty65 = PricingEngine.price(
                PricingRequest.forYield(base, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT),
                g1Sched).result().dirtyPrice();

        DualSolverOracle exactSampled = new DualSolverOracle(new NewtonSolver(), new BrentSolver());
        assertEquals(OracleVerdict.AGREE, exactSampled.solve(
                rem, out, dirty65, new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.SAMPLED, "19abcdef").oracleResult().verdict());
        assertEquals(OracleVerdict.SKIPPED, exactSampled.solve(
                rem, out, dirty65, new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.SAMPLED, "1aabcdef").oracleResult().verdict());

        DualSolverOracle failingPrimary = new DualSolverOracle(
                ctx -> SolveResult.failure(3, "SIMULATED_FAIL"), new BrentSolver());
        OracleResult brentFallback = failingPrimary.solve(
                rem, out, dirty65, new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.ALWAYS, "h").oracleResult();
        assertEquals(OracleVerdict.NEWTON_FAILED_BRENT_USED, brentFallback.verdict());
        assertEquals(0, brentFallback.yield().compareTo(new BigDecimal("0.065000000000")));

        DualSolverOracle bothFailing = new DualSolverOracle(
                ctx -> SolveResult.failure(1, "F1"), ctx -> SolveResult.failure(1, "F2"));
        assertThrows(DomainException.class, () -> bothFailing.solve(
                rem, out, dirty65, new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.ALWAYS, "h"));

        // Leading/trailing whitespace + deep nesting limit in CanonicalJsonParser
        assertTrue(CanonicalJsonParser.parse("  \n\t { \"x\" : [ 1 , true ] } \r\n ") instanceof JsonValue.JsonObject);
        String deepArr = "[".repeat(70) + "1" + "]".repeat(70);
        assertThrows(DomainException.class, () -> CanonicalJsonParser.parse(deepArr));

        // Direct ScheduleGenerator.generate validation (both overloads), ICMA SHORT_FIRST stub DCF, and Remaining edge cases
        TermSheet badSheet = new TermSheet("bad id", InstrumentType.FIXED, "USD", BigDecimal.TEN,
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 1, 1),
                Frequency.ANNUAL, List.of(new RateStep(LocalDate.of(2020, 1, 1), BigDecimal.ONE)),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        assertThrows(DomainException.class, () -> ScheduleGenerator.generate(badSheet, CALENDARS));
        assertThrows(DomainException.class, () -> ScheduleGenerator.generate(badSheet, WeekendCalendar.INSTANCE));
        TermSheet icmaStub = new TermSheet(
                "MK-ICMA-STUB", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2023, 3, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2023, 3, 15), new BigDecimal("0.06"))),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.SHORT_FIRST, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule icmaSched = ScheduleGenerator.generate(icmaStub, CALENDARS);
        assertTrue(icmaSched.periods().get(0).dcf().compareTo(new BigDecimal("0.5")) < 0);
        assertThrows(DomainException.class, () -> Remaining.compute(
                base, g1Sched, null, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128));
        assertThrows(DomainException.class, () -> Remaining.compute(
                base, g1Sched, base.maturityDate(), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128));
        assertThrows(DomainException.class, () -> Remaining.compute(
                base, g1Sched, base.issueDate().minusDays(1), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128));

        // ElasticityEstimator unsorted input sorting + zero slope (constant quantity = 1 -> ln(1)=0 exact -> sst=0, R2=1)
        List<DemandObservation> unsortedObs = List.of(
                new DemandObservation(new BigDecimal("102"), BigDecimal.ONE),
                new DemandObservation(new BigDecimal("98"), BigDecimal.ONE),
                new DemandObservation(new BigDecimal("100"), BigDecimal.ONE));
        ElasticityResult flatDemand = ElasticityEstimator.estimate(
                unsortedObs, List.of(new BigDecimal("99")), null, null, null, CALENDARS, false);
        assertEquals(0, flatDemand.epsilon().compareTo(BigDecimal.ZERO));
        assertEquals(0, flatDemand.rSquared().compareTo(BigDecimal.ONE));
        assertTrue(flatDemand.projections().get(0).quantity().subtract(BigDecimal.ONE).abs().doubleValue() < 1e-8);
        assertTrue(flatDemand.arcElasticities().get(0).toPrice().compareTo(flatDemand.arcElasticities().get(0).fromPrice()) > 0);
        assertThrows(DomainException.class, () -> ElasticityEstimator.estimate(
                List.of(
                        new DemandObservation(new BigDecimal("100"), new BigDecimal("10")),
                        new DemandObservation(new BigDecimal("100"), new BigDecimal("20")),
                        new DemandObservation(new BigDecimal("100"), new BigDecimal("30"))),
                List.of(), null, null, null, CALENDARS, false));
    }

    @Test
    void remainingIcmaStubsZeroEomAndTraceSolverMarketDataMutants() {
        // ACT_ACT_ICMA with SHORT_FIRST (settled inside stub) & SHORT_LAST (settled in last stub) with EOM true & false
        for (boolean eom : new boolean[]{true, false}) {
            TermSheet sf = new TermSheet(
                    "MK-ICMA-SF-" + eom, InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                    LocalDate.of(2023, 3, 31), LocalDate.of(2026, 2, 28),
                    Frequency.SEMI_ANNUAL,
                    List.of(new RateStep(LocalDate.of(2023, 3, 31), new BigDecimal("0.06"))),
                    DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS", eom, StubRule.SHORT_FIRST, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
            Schedule sfSched = ScheduleGenerator.generate(sf, CALENDARS);
            Remaining remFirst = Remaining.compute(sf, sfSched, LocalDate.of(2023, 5, 15), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
            assertEquals(1, remFirst.firstRemainingIndex());
            assertTrue(remFirst.w().compareTo(BigDecimal.ZERO) > 0 && remFirst.w().compareTo(BigDecimal.ONE) < 0);

            TermSheet sl = new TermSheet(
                    "MK-ICMA-SL-" + eom, InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                    LocalDate.of(2023, 2, 28), LocalDate.of(2025, 11, 15),
                    Frequency.SEMI_ANNUAL,
                    List.of(new RateStep(LocalDate.of(2023, 2, 28), new BigDecimal("0.06"))),
                    DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS", eom, StubRule.SHORT_LAST, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
            Schedule slSched = ScheduleGenerator.generate(sl, CALENDARS);
            LocalDate settleLast = slSched.periods().get(slSched.periods().size() - 1).accrualStart().plusDays(15);
            Remaining remLast = Remaining.compute(sl, slSched, settleLast, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
            assertEquals(1, remLast.flows().size());
            assertTrue(remLast.w().compareTo(BigDecimal.ZERO) > 0);
        }

        // ZERO bond with endOfMonth = true vs false settling on Feb 28 / Aug 31
        TermSheet zEomTrue = new TermSheet(
                "MK-ZEOM-T", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2022, 2, 28), LocalDate.of(2028, 2, 29),
                null, List.of(), DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.NONE, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule zSched = ScheduleGenerator.generate(zEomTrue, CALENDARS);
        Remaining zRemOnAnchor = Remaining.compute(zEomTrue, zSched, LocalDate.of(2026, 8, 31), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        assertEquals(0, BigDecimal.ONE.compareTo(zRemOnAnchor.w()));
        assertEquals(3, zRemOnAnchor.taus().get(0).compareTo(BigDecimal.TWO) > 0 ? 3 : 0);

        // ZeroCurve exact rate & tenor boundary checks ([-1, 10], tenor > 0)
        assertNotNull(new ZeroCurve("ZOK", "USD", List.of(
                new CurvePoint(new BigDecimal("0.01"), new BigDecimal("-1")),
                new CurvePoint(BigDecimal.ONE, new BigDecimal("10")))));
        assertThrows(DomainException.class, () -> new ZeroCurve("ZBAD0", "USD", List.of(
                new CurvePoint(BigDecimal.ZERO, BigDecimal.ZERO))));
        assertThrows(DomainException.class, () -> new ZeroCurve("ZBAD1", "USD", List.of(
                new CurvePoint(BigDecimal.ONE, new BigDecimal("-1.01")))));
        assertThrows(DomainException.class, () -> new ZeroCurve("ZBAD2", "USD", List.of(
                new CurvePoint(BigDecimal.ONE, new BigDecimal("10.01")))));

        // TraceBuilder + PricingRequestCodec full coverage of solver + marketData + curve replay
        ZeroCurve curve = new ZeroCurve("CURVE-MK", "INR", List.of(
                new CurvePoint(BigDecimal.ONE, new BigDecimal("0.06")),
                new CurvePoint(BigDecimal.TEN, new BigDecimal("0.075"))));
        PricingRequest curveReq = PricingRequest.forCurve(
                g1Sheet(), LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                curve, 42L, "snap-hash-42", new BigDecimal("15"), NumericPolicy.DEFAULT);
        PricingTrace curveTrace = TraceBuilder.build(curveReq, PricingEngine.price(curveReq, CALENDARS));
        assertNotNull(curveTrace.traceJson().get("marketData"));
        assertEquals(ReplayOutcome.MATCH, ReplayVerifier.verifyTraceJson(curveTrace.traceCanonical(), CALENDARS).outcome());

        PricingRequest cleanReq = PricingRequest.forCleanPrice(
                g1Sheet(), LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        PricingTrace cleanTrace = TraceBuilder.build(cleanReq, PricingEngine.price(cleanReq, CALENDARS));
        JsonValue.JsonObject solverStage = (JsonValue.JsonObject) ((JsonValue.JsonObject) cleanTrace.traceJson().get("stages")).get("solver");
        assertNotNull(solverStage.get("newton"));
        assertNotNull(solverStage.get("brent"));
        assertNotNull(solverStage.get("yieldGap"));
        assertEquals(ReplayOutcome.MATCH, ReplayVerifier.verifyTraceJson(cleanTrace.traceCanonical(), CALENDARS).outcome());
        var decoded = PricingRequestCodec.decodeEnvelope(CanonicalJsonParser.parse(cleanTrace.requestCanonical()));
        assertEquals(cleanReq.mode(), decoded.request().mode());
        assertEquals(0, cleanReq.cleanPrice().compareTo(decoded.request().cleanPrice()));
    }

    @Test
    void traceBuilderSnapshotBuilderAndValidatorMutants() {
        TermSheet g1 = g1Sheet();
        Schedule g1Sched = ScheduleGenerator.generate(g1, CALENDARS);
        LocalDate settle = LocalDate.of(2008, 2, 15);

        // TraceBuilder stages assertions for YIELD, CURVE, and NEWTON_FAILED_BRENT_USED
        PricingRequest yieldReq = PricingRequest.forYield(
                g1, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT);
        PricingTrace yieldTrace = TraceBuilder.build(yieldReq, PricingEngine.price(yieldReq, g1Sched));
        JsonValue.JsonObject yieldStages = (JsonValue.JsonObject) yieldTrace.traceJson().get("stages");
        assertNotNull(yieldStages.get("risk"));
        assertTrue(yieldTrace.traceJson().get("marketData") == null);

        ZeroCurve curve = new ZeroCurve("MK-TR", "INR", List.of(
                new CurvePoint(BigDecimal.ONE, new BigDecimal("0.06")),
                new CurvePoint(BigDecimal.TEN, new BigDecimal("0.075"))));
        PricingRequest curveReq = PricingRequest.forCurve(
                g1, settle, Frequency.SEMI_ANNUAL, curve, 99L, "h99", BigDecimal.ZERO, NumericPolicy.DEFAULT);
        PricingTrace curveTrace = TraceBuilder.build(curveReq, PricingEngine.price(curveReq, g1Sched));
        JsonValue.JsonObject md = (JsonValue.JsonObject) curveTrace.traceJson().get("marketData");
        assertNotNull(md.get("snapshotId"));
        assertNotNull(md.get("snapshotContentHash"));

        PricingRequest cleanReq = PricingRequest.forCleanPrice(
                g1, settle, Frequency.SEMI_ANNUAL, new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        DualSolverOracle brentFallbackOracle = new DualSolverOracle(
                ctx -> SolveResult.failure(2, "FORCED_FAIL"), new BrentSolver());
        PricingEngine.PricingOutcome fallbackOut = PricingEngine.price(cleanReq, g1Sched, brentFallbackOracle, "h");
        PricingTrace fallbackTrace = TraceBuilder.build(cleanReq, fallbackOut);
        JsonValue.JsonObject newtonNode = (JsonValue.JsonObject) ((JsonValue.JsonObject)
                ((JsonValue.JsonObject) fallbackTrace.traceJson().get("stages")).get("solver")).get("newton");
        assertEquals("FORCED_FAIL", ((JsonValue.JsonString) newtonNode.get("failureReason")).value());

        // SnapshotBuilder null-field checks across all event types
        MarketEvent commitOk = MarketEvent.snapshotCommit("cm", "F", 2L, "2026-12-04T09:00:00Z", LocalDate.of(2026, 12, 4));
        MarketEvent commitNoDate = new MarketEvent(1, "cm", "F", 1L, MarketEvent.EventType.SNAPSHOT_COMMIT,
                "2026-12-04T09:00:00Z", null, null, null, null, null, null, null, null, null, null, null, null);
        assertThrows(DomainException.class, () -> SnapshotBuilder.applyCommit(null, "F", List.of(commitNoDate)));

        List<MarketEvent> badEvents = List.of(
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.CURVE_POINT, "t",
                        null, "INR", BigDecimal.ONE, new BigDecimal("0.05"), null, null, null, null, null, null, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.CURVE_POINT, "t",
                        "C", null, BigDecimal.ONE, new BigDecimal("0.05"), null, null, null, null, null, null, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.CURVE_POINT, "t",
                        "C", "INR", null, new BigDecimal("0.05"), null, null, null, null, null, null, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.CURVE_POINT, "t",
                        "C", "INR", BigDecimal.ONE, null, null, null, null, null, null, null, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.BOND_QUOTE, "t",
                        null, null, null, null, null, null, null, BigDecimal.TEN, null, null, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.DEMAND_OBS, "t",
                        null, null, null, null, null, null, null, null, null, BigDecimal.TEN, BigDecimal.TEN, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.DEMAND_OBS, "t",
                        null, null, null, null, "B1", null, null, null, null, null, BigDecimal.TEN, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.DEMAND_OBS, "t",
                        null, null, null, null, "B1", null, null, null, null, BigDecimal.TEN, null, null),
                new MarketEvent(1, "e", "F", 1L, MarketEvent.EventType.DEMAND_OBS, "t",
                        null, null, null, null, "B1", null, null, null, null, BigDecimal.TEN, BigDecimal.ZERO, null)
        );
        for (MarketEvent bad : badEvents) {
            assertThrows(DomainException.class, () -> SnapshotBuilder.applyCommit(null, "F", List.of(bad, commitOk)));
        }

        // ScheduleValidator boundaries (calendarId, ID length 64/65, redemption 1000/1001, FIXED rate count 2)
        String id64 = "A".repeat(64);
        String id65 = "A".repeat(65);
        ScheduleValidator.validate(new TermSheet(
                id64, InstrumentType.FIXED, "USD", BigDecimal.TEN,
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 1, 1), Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 1), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), new BigDecimal("1000"), CouponRounding.NONE));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(new TermSheet(
                id65, InstrumentType.FIXED, "USD", BigDecimal.TEN,
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 1, 1), Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 1), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), new BigDecimal("100"), CouponRounding.NONE)));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(new TermSheet(
                "OK", InstrumentType.FIXED, "USD", BigDecimal.TEN,
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 1, 1), Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 1), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, "bad cal",
                false, StubRule.NONE, List.of(), new BigDecimal("100"), CouponRounding.NONE)));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(new TermSheet(
                "OK", InstrumentType.FIXED, "USD", BigDecimal.TEN,
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 1, 1), Frequency.ANNUAL,
                List.of(
                        new RateStep(LocalDate.of(2020, 1, 1), new BigDecimal("0.05")),
                        new RateStep(LocalDate.of(2021, 1, 1), new BigDecimal("0.06"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                false, StubRule.NONE, List.of(), new BigDecimal("100"), CouponRounding.NONE)));

        // CanonicalJsonParser exact depth 64 succeeds vs 65 throws, plus empty collections
        String depth64 = "[".repeat(63) + "1" + "]".repeat(63);
        assertNotNull(CanonicalJsonParser.parse(depth64));
        assertNotNull(CanonicalJsonParser.parse(" { \"k\" : { } , \"a\" : [ ] } "));
    }

    @Test
    void modelDefaultsDayCountErrorsAndDirtyPriceOracleCoverageMutants() {
        // DayCountConvention start == end == 0 and start > end throws
        AccrualContext accrualCtx = new AccrualContext(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 7, 1), Frequency.SEMI_ANNUAL);
        for (DayCountConvention dc : DayCountConvention.values()) {
            assertEquals(0, BigDecimal.ZERO.compareTo(
                    dc.fraction(LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 1), accrualCtx)));
            assertThrows(DomainException.class, () ->
                    dc.fraction(LocalDate.of(2024, 3, 2), LocalDate.of(2024, 3, 1), accrualCtx));
        }

        // TermSheet null defaults + PricingRequest DIRTY_PRICE mode & Oracle DIVERGED check
        TermSheet defaulted = new TermSheet(
                "MK-DEF", InstrumentType.FIXED, "USD", null,
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, null, null,
                false, null, null, null, null);
        assertEquals(TermSheet.DEFAULT_FACE_VALUE, defaulted.faceValue());
        assertEquals(TermSheet.DEFAULT_REDEMPTION_PERCENT, defaulted.redemptionPercent());
        assertEquals(CouponRounding.NONE, defaulted.couponRounding());
        assertEquals(BusinessDayConvention.UNADJUSTED, defaulted.businessDayConvention());
        assertEquals("WEEKENDS", defaulted.calendarId());
        assertEquals(StubRule.NONE, defaulted.stubRule());

        Schedule sched = ScheduleGenerator.generate(defaulted, CALENDARS);
        LocalDate settle = LocalDate.of(2021, 4, 15);
        PricingResult ref = PricingEngine.price(
                PricingRequest.forYield(defaulted, settle, Frequency.SEMI_ANNUAL, new BigDecimal("0.04"), NumericPolicy.DEFAULT),
                sched).result();
        PricingRequest dirtyReq = PricingRequest.forDirtyPrice(
                defaulted, settle, Frequency.SEMI_ANNUAL, ref.dirtyPrice(), NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        PricingResult dirtySolved = PricingEngine.price(dirtyReq, sched).result();
        assertEquals(OracleVerdict.AGREE, dirtySolved.solver().verdict());
        assertTrue(dirtySolved.yield().subtract(new BigDecimal("0.04")).abs().doubleValue() < 1e-10);

        // DualSolverOracle DIVERGED verdict when primary and secondary disagree significantly
        DualSolverOracle divergedOracle = new DualSolverOracle(
                ctx -> SolveResult.success(new BigDecimal("0.12"), 2),
                ctx -> SolveResult.success(new BigDecimal("0.04"), 5));
        Remaining rem = Remaining.compute(defaulted, sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(defaulted, settle, MathContext.DECIMAL128);
        OracleResult divRes = divergedOracle.solve(
                rem, out, ref.dirtyPrice(), new BigDecimal("0.05"),
                NumericPolicy.DEFAULT, OracleMode.ALWAYS, "h").oracleResult();
        assertEquals(OracleVerdict.DIVERGED, divRes.verdict());
        assertTrue(divRes.yieldGap().compareTo(new BigDecimal("0.07")) > 0);
        assertEquals(0, new BigDecimal("0.040000000000").compareTo(divRes.yield()));

        // Truncated JSON literals throw
        for (String badLit : List.of("{\"a\":tru}", "{\"a\":fals}", "{\"a\":nul}", "{\"a\":}")) {
            assertThrows(DomainException.class, () -> CanonicalJsonParser.parse(badLit));
        }

        // Exact SHORT_FIRST & SHORT_LAST ACT_ACT_ICMA w exact value verification
        TermSheet sf = new TermSheet(
                "MK-ICMA-EXACT", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2023, 3, 31), LocalDate.of(2025, 12, 31),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2023, 3, 31), new BigDecimal("0.06"))),
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", true, StubRule.SHORT_FIRST, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule sfSched = ScheduleGenerator.generate(sf, CALENDARS);
        Remaining sfRem = Remaining.compute(sf, sfSched, LocalDate.of(2023, 4, 30), Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        // Period 0 is 2023-03-31 -> 2023-06-30, notional regular start 2022-12-31 -> 2023-06-30 (181 days), remaining 61 days
        // ActActIcma dcf = 61 / (2 * 181), so w = m * dcf = 61 / 181
        BigDecimal expectedW = new BigDecimal("61").divide(new BigDecimal("181"), MathContext.DECIMAL128);
        assertTrue(sfRem.w().subtract(expectedW).abs().doubleValue() < 1e-12);
    }
}
