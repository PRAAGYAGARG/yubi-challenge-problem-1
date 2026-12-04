package com.yubi.bondengine.domain.trace;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Trace internal consistency (INV-13) and repeated deterministic hashing (INV-01 domain check).
 */
class TraceConsistencyTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Test
    void traceFlowsSumToDirtyValueAndRecomputeMatchesHashes() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingRequest req = PricingRequest.forYield(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT);

        Schedule sched = ScheduleGenerator.generate(g1, CALENDARS);
        PricingEngine.PricingOutcome outcome = PricingEngine.price(req, sched);
        PricingTrace trace = TraceBuilder.build(req, outcome);

        assertThat(Sha256.hex(trace.requestCanonical())).isEqualTo(trace.inputHash());
        assertThat(Sha256.hex(CanonicalJson.write(trace.resultJson()))).isEqualTo(trace.outputHash());
        assertThat(Sha256.hex(trace.traceCanonical())).isEqualTo(trace.traceHash());

        JsonValue.JsonObject stages = (JsonValue.JsonObject) trace.traceJson().get("stages");
        JsonValue.JsonArray flows = (JsonValue.JsonArray) stages.get("flows");
        JsonValue.JsonArray schedArr = (JsonValue.JsonArray) stages.get("schedule");
        JsonValue.JsonObject aggs = (JsonValue.JsonObject) stages.get("aggregates");

        BigDecimal dirtyValue = new BigDecimal(((JsonValue.JsonString) aggs.get("dirtyValue")).value());
        BigDecimal sumPv = BigDecimal.ZERO;
        BigDecimal v = BigDecimal.ONE.divide(
                BigDecimal.ONE.add(new BigDecimal("0.065").divide(BigDecimal.valueOf(2), MathContext.DECIMAL128), MathContext.DECIMAL128),
                MathContext.DECIMAL128);

        for (int i = 0; i < flows.elements().size(); i++) {
            JsonValue.JsonObject f = (JsonValue.JsonObject) flows.elements().get(i);
            JsonValue.JsonObject s = (JsonValue.JsonObject) schedArr.elements().get(i);
            BigDecimal tau = new BigDecimal(((JsonValue.JsonString) f.get("tau")).value());
            BigDecimal df = new BigDecimal(((JsonValue.JsonString) f.get("discountFactor")).value());
            BigDecimal pv = new BigDecimal(((JsonValue.JsonString) f.get("presentValue")).value());
            BigDecimal cf = new BigDecimal(((JsonValue.JsonString) s.get("totalCashflow")).value());

            BigDecimal expectedDf = BigDecimalMath.pow(v, tau, MathContext.DECIMAL128);
            assertThat(df.subtract(expectedDf).abs()).isLessThan(new BigDecimal("1e-15"));
            assertThat(pv.subtract(cf.multiply(df)).abs()).isLessThan(new BigDecimal("1e-13"));
            sumPv = sumPv.add(pv);
        }
        assertThat(sumPv.subtract(dirtyValue).abs()).isLessThan(new BigDecimal("1e-14"));
    }

    @Test
    void repeatedExecutionProducesByteIdenticalResultAndTrace() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingRequest req = PricingRequest.forYield(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT);

        PricingTrace baseline = TraceBuilder.build(req, PricingEngine.price(req, CALENDARS));
        String baselineResult = CanonicalJson.write(baseline.resultJson());
        for (int i = 0; i < 200; i++) {
            PricingTrace next = TraceBuilder.build(req, PricingEngine.price(req, CALENDARS));
            assertThat(CanonicalJson.write(next.resultJson())).isEqualTo(baselineResult);
            assertThat(next.traceCanonical()).isEqualTo(baseline.traceCanonical());
        }
    }
}
