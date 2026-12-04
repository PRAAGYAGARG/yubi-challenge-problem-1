package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.EngineVersion;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.solver.OracleMode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tamper and replay verification tests (INV-14, Section 7.6).
 */
class ReplayVerifierTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Test
    void untouchedTracesMatchAcrossAllPricingModes() {
        TermSheet g1 = g1TermSheet();
        PricingRequest yieldReq = PricingRequest.forYield(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT);
        PricingRequest cleanReq = PricingRequest.forCleanPrice(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        ZeroCurve curve = new ZeroCurve("USD-Z", "USD", List.of(
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.05")),
                new CurvePoint(new BigDecimal("10"), new BigDecimal("0.055"))));
        PricingRequest curveReq = PricingRequest.forCurve(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                curve, 17L, "snap-hash-17", new BigDecimal("25"), NumericPolicy.DEFAULT);

        for (PricingRequest req : List.of(yieldReq, cleanReq, curveReq)) {
            PricingTrace trace = TraceBuilder.build(req, PricingEngine.price(req, CALENDARS));
            ReplayVerifier.ReplayResult storedRes = ReplayVerifier.verifyStored(
                    trace.inputHash(),
                    trace.engineVersion(),
                    trace.requestCanonical(),
                    trace.outputHash(),
                    trace.traceCanonical(),
                    CALENDARS);
            assertThat(storedRes.outcome()).isEqualTo(ReplayOutcome.MATCH);
            assertThat(storedRes.firstDiffPath()).isNull();

            ReplayVerifier.ReplayResult jsonRes = ReplayVerifier.verifyTraceJson(trace.traceCanonical(), CALENDARS);
            assertThat(jsonRes.outcome()).isEqualTo(ReplayOutcome.MATCH);
        }

        // Also cover DIRTY_PRICE, ZERO, AMORTIZING, and OracleMode.OFF + SKIPPED in trace/replay
        TermSheet amort = new TermSheet(
                "AMORT-R", InstrumentType.AMORTIZING, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.09"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE,
                List.of(new com.yubi.bondengine.domain.model.AmortStep(
                        LocalDate.of(2021, 1, 15), new BigDecimal("0.4"))),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingRequest dirtyOff = PricingRequest.forDirtyPrice(
                amort, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                new BigDecimal("98.5"), NumericPolicy.DEFAULT, OracleMode.OFF);
        PricingTrace dirtyTrace = TraceBuilder.build(dirtyOff, PricingEngine.price(dirtyOff, CALENDARS));
        assertThat(ReplayVerifier.verifyTraceJson(dirtyTrace.traceCanonical(), CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.MATCH);

        // Verify diagnostics field in trace JSON is ignored during hash verification
        String withDiag = dirtyTrace.traceCanonical().substring(0, dirtyTrace.traceCanonical().length() - 1)
                + ",\"diagnostics\":{\"latencyMicros\":123}}";
        assertThat(ReplayVerifier.verifyTraceJson(withDiag, CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.MATCH);
    }

    @Test
    void corruptInputsAndCodecValidationErrors() {
        assertThat(ReplayVerifier.verifyStored(null, "1.0.0", "{}", "h", null, CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.STORED_RECORD_CORRUPT);
        String badJson = "{invalid";
        assertThat(ReplayVerifier.verifyStored(Sha256.hex(badJson), "1.0.0", badJson, "h", null, CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.STORED_RECORD_CORRUPT);
        assertThat(ReplayVerifier.verifyTraceJson("[]", CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.STORED_RECORD_CORRUPT);
        assertThat(ReplayVerifier.verifyTraceJson("{\"inputHash\":\"abc\"}", CALENDARS).outcome())
                .isEqualTo(ReplayOutcome.STORED_RECORD_CORRUPT);
    }

    @Test
    void detectsCorruptRequestOutputMismatchAndEngineVersionMismatch() {
        PricingRequest req = PricingRequest.forYield(
                g1TermSheet(), LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT);
        PricingTrace trace = TraceBuilder.build(req, PricingEngine.price(req, CALENDARS));

        // 1. Alter one digit in stored request -> STORED_RECORD_CORRUPT
        String tamperedRequest = trace.requestCanonical().replace("0.065", "0.066");
        ReplayVerifier.ReplayResult corrupt = ReplayVerifier.verifyStored(
                trace.inputHash(),
                trace.engineVersion(),
                tamperedRequest,
                trace.outputHash(),
                trace.traceCanonical(),
                CALENDARS);
        assertThat(corrupt.outcome()).isEqualTo(ReplayOutcome.STORED_RECORD_CORRUPT);

        // 2. Alter one digit of stored output hash -> MISMATCH
        String badHash = (trace.outputHash().startsWith("0") ? "1" : "0") + trace.outputHash().substring(1);
        ReplayVerifier.ReplayResult hashMismatch = ReplayVerifier.verifyStored(
                trace.inputHash(),
                trace.engineVersion(),
                trace.requestCanonical(),
                badHash,
                trace.traceCanonical(),
                CALENDARS);
        assertThat(hashMismatch.outcome()).isEqualTo(ReplayOutcome.MISMATCH);
        assertThat(hashMismatch.firstDiffPath()).isEqualTo("$.outputHash");

        // 3. Alter one digit inside stored trace -> MISMATCH with differing JSON path
        String tamperedTrace = trace.traceCanonical().replace("94.6343616213", "94.6343616214");
        ReplayVerifier.ReplayResult treeMismatch = ReplayVerifier.verifyStored(
                trace.inputHash(),
                trace.engineVersion(),
                trace.requestCanonical(),
                badHash,
                tamperedTrace,
                CALENDARS);
        assertThat(treeMismatch.outcome()).isEqualTo(ReplayOutcome.MISMATCH);
        assertThat(treeMismatch.firstDiffPath()).isEqualTo("$.stages.aggregates.cleanPrice");

        String tamperedAggOnly = trace.traceCanonical().replace(
                "\"cleanPrice\":\"94.6343616213\"", "\"cleanPrice\":\"94.6343616214\"");
        ReplayVerifier.ReplayResult aggMismatch = ReplayVerifier.verifyStored(
                trace.inputHash(),
                trace.engineVersion(),
                trace.requestCanonical(),
                trace.outputHash(),
                tamperedAggOnly,
                CALENDARS);
        assertThat(aggMismatch.outcome()).isEqualTo(ReplayOutcome.MISMATCH);
        assertThat(aggMismatch.firstDiffPath()).isEqualTo("$.stages.aggregates.cleanPrice");

        // 4. Engine version mismatch (hashes recomputed under another version label, outputs still match)
        String oldVersionReq = trace.requestCanonical().replace(
                "\"engineVersion\":\"" + EngineVersion.ENGINE_NUMERIC_VERSION + "\"",
                "\"engineVersion\":\"0.9.0\"");
        String oldInputHash = Sha256.hex(oldVersionReq);
        ReplayVerifier.ReplayResult versionMismatch = ReplayVerifier.verifyStored(
                oldInputHash,
                "0.9.0",
                oldVersionReq,
                trace.outputHash(),
                trace.traceCanonical(),
                CALENDARS);
        assertThat(versionMismatch.outcome()).isEqualTo(ReplayOutcome.ENGINE_VERSION_MISMATCH);
    }

    private static TermSheet g1TermSheet() {
        return new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
    }
}
