package com.yubi.bondengine.application;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.yubi.bondengine.adapter.out.memory.InMemoryEventBus;
import com.yubi.bondengine.adapter.out.memory.InMemoryTraceRepository;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Determinism across 10,000 repeats and thread counts 1, 2, 8 (INV-01).
 */
class DeterminismTest {

    @Test
    void tenThousandRepeatsAcrossThreadCountsProduceByteIdenticalResultAndTrace() throws Exception {
        PricingService service = new PricingService(
                new RequestNormaliser(null, NumericPolicy.DEFAULT, com.yubi.bondengine.domain.solver.OracleMode.ALWAYS),
                CalendarRegistry.defaultRegistry(),
                Caffeine.newBuilder().maximumSize(1000).build(),
                new DualSolverOracle(),
                new InMemoryTraceRepository(),
                new InMemoryEventBus(),
                new InMemoryEventBus(),
                new SimpleMeterRegistry(),
                true);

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

        PricingService.PricedResult baseline = service.priceNormalised(req);
        String expectedResultJson = CanonicalJson.write(baseline.trace().resultJson());
        String expectedTraceJson = baseline.trace().traceCanonical();

        int[] threadCounts = {1, 2, 8};
        for (int threads : threadCounts) {
            int perThread = 10_000 / threads;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            try {
                List<Callable<Void>> tasks = new ArrayList<>(threads);
                for (int t = 0; t < threads; t++) {
                    tasks.add(() -> {
                        for (int i = 0; i < perThread; i++) {
                            PricingService.PricedResult res = service.priceNormalised(req);
                            assertThat(CanonicalJson.write(res.trace().resultJson())).isEqualTo(expectedResultJson);
                            assertThat(res.trace().traceCanonical()).isEqualTo(expectedTraceJson);
                        }
                        return null;
                    });
                }
                for (Future<Void> f : pool.invokeAll(tasks)) {
                    f.get();
                }
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
