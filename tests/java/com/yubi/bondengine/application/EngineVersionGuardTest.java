package com.yubi.bondengine.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.AmortStep;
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
import com.yubi.bondengine.domain.trace.TraceBuilder;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Engine version change-detector guard: golden outputHash values for G1-G7 (INV-22).
 */
class EngineVersionGuardTest {

    @Test
    void goldenOutputHashesMatchStoredHashesForCurrentEngineVersion() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> stored;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("golden/hashes.json")) {
            assertThat(is).as("tests/resources/golden/hashes.json must exist").isNotNull();
            stored = mapper.readValue(is, new TypeReference<>() {
            });
        }
        assertThat(stored.get("engineVersion")).isEqualTo(EngineVersion.ENGINE_NUMERIC_VERSION);
        @SuppressWarnings("unchecked")
        Map<String, String> expectedHashes = (Map<String, String>) stored.get("hashes");

        Map<String, String> actualHashes = computeGoldenHashes();
        assertThat(actualHashes).containsExactlyInAnyOrderEntriesOf(expectedHashes);
    }

    static Map<String, String> computeGoldenHashes() {
        CalendarRegistry cal = CalendarRegistry.defaultRegistry();
        Map<String, String> hashes = new LinkedHashMap<>();

        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        hashes.put("G1", hash(PricingRequest.forYield(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT), cal));

        TermSheet g2 = new TermSheet(
                "G2", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.10"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        hashes.put("G2", hash(PricingRequest.forYield(
                g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.08"), NumericPolicy.DEFAULT), cal));

        TermSheet g3 = new TermSheet(
                "G3", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.08"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        hashes.put("G3", hash(PricingRequest.forYield(
                g3, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.08"), NumericPolicy.DEFAULT), cal));

        TermSheet g4 = new TermSheet(
                "G4", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2026, 6, 30), LocalDate.of(2030, 6, 30),
                null, List.of(),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        hashes.put("G4", hash(PricingRequest.forYield(
                g4, LocalDate.of(2026, 6, 30), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.07"), NumericPolicy.DEFAULT), cal));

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
        hashes.put("G5", hash(PricingRequest.forYield(
                g5, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                new BigDecimal("0.10"), NumericPolicy.DEFAULT), cal));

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
        hashes.put("G6", hash(PricingRequest.forYield(
                g6, LocalDate.of(2020, 1, 15), Frequency.ANNUAL,
                new BigDecimal("0.07"), NumericPolicy.DEFAULT), cal));

        ZeroCurve g7Curve = new ZeroCurve("USD-ZERO", "USD", List.of(
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.05")),
                new CurvePoint(new BigDecimal("10"), new BigDecimal("0.05"))));
        hashes.put("G7", hash(PricingRequest.forCurve(
                g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                g7Curve, 1L, "golden-curve-1", BigDecimal.ZERO, NumericPolicy.DEFAULT), cal));

        return hashes;
    }

    private static String hash(PricingRequest req, CalendarRegistry cal) {
        return TraceBuilder.build(req, PricingEngine.price(req, cal)).outputHash();
    }
}
