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
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * High-concurrency stress test with 64 worker threads across mixed operations (INV-20).
 */
class ConcurrencyStressTest {

    @Test
    void sixtyFourThreadsMixedOperationsMatchSingleThreadBaselineWithZeroLeaks() throws Exception {
        InMemoryTraceRepository traceRepo = new InMemoryTraceRepository();
        InMemoryEventBus eventBus = new InMemoryEventBus();
        RequestNormaliser normaliser = new RequestNormaliser(null, NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        PricingService pricingService = new PricingService(
                normaliser,
                CalendarRegistry.defaultRegistry(),
                Caffeine.newBuilder().maximumSize(50_000).build(),
                new DualSolverOracle(),
                traceRepo,
                eventBus,
                eventBus,
                new SimpleMeterRegistry(),
                true);
        ReplayService replayService = new ReplayService(
                traceRepo, eventBus, CalendarRegistry.defaultRegistry(), new SimpleMeterRegistry());
        ThreadPoolExecutor pricingPool = new ThreadPoolExecutor(
                Math.max(2, Runtime.getRuntime().availableProcessors()),
                Math.max(2, Runtime.getRuntime().availableProcessors()),
                0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1024));
        Semaphore batchSemaphore = new Semaphore(4);
        BatchPricingService batchService = new BatchPricingService(
                normaliser, pricingService, pricingPool, batchSemaphore, 10_000, 64, Duration.ofSeconds(30));

        TermSheet g1 = new TermSheet(
                "STRESS-G1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        PricingRequest yieldReq = PricingRequest.forYield(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT);
        PricingRequest cleanReq = PricingRequest.forCleanPrice(
                g1, LocalDate.of(2008, 2, 15), Frequency.SEMI_ANNUAL,
                new BigDecimal("94.6343616213"), NumericPolicy.DEFAULT, OracleMode.ALWAYS);

        String baselineYieldHash = pricingService.priceNormalised(yieldReq).trace().outputHash();
        String baselineYieldInputHash = pricingService.priceNormalised(yieldReq).trace().inputHash();
        String baselineCleanHash = pricingService.priceNormalised(cleanReq).trace().outputHash();

        int threads = 64;
        ExecutorService callers = Executors.newFixedThreadPool(threads);
        AtomicBoolean stop = new AtomicBoolean(false);
        try {
            List<Future<Integer>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(callers.submit(() -> {
                    int ops = 0;
                    while (!stop.get()) {
                        int mod = (tid + ops) % 4;
                        if (mod == 0) {
                            assertThat(pricingService.priceNormalised(yieldReq).trace().outputHash())
                                    .isEqualTo(baselineYieldHash);
                        } else if (mod == 1) {
                            assertThat(pricingService.priceNormalised(cleanReq).trace().outputHash())
                                    .isEqualTo(baselineCleanHash);
                        } else if (mod == 2) {
                            assertThat(replayService.replayByHash(baselineYieldInputHash).outcome())
                                    .isEqualTo(ReplayOutcome.MATCH);
                        } else {
                            try {
                                BatchPricingService.BatchOutcome out = batchService.priceNormalisedBatch(
                                        List.of(yieldReq, cleanReq));
                                assertThat(out.succeeded()).isEqualTo(2);
                            } catch (com.yubi.bondengine.domain.error.DomainException saturated) {
                                // 429 TOO_MANY_REQUESTS is expected when >4 concurrent batches contend
                                assertThat(saturated.code())
                                        .isEqualTo(com.yubi.bondengine.domain.error.ErrorCode.TOO_MANY_REQUESTS);
                            }
                        }
                        ops++;
                    }
                    return ops;
                }));
            }
            Thread.sleep(2_000L);
            stop.set(true);
            int totalOps = 0;
            for (Future<Integer> f : futures) {
                totalOps += f.get(10, TimeUnit.SECONDS);
            }
            assertThat(totalOps).isGreaterThan(1_000);
            assertThat(batchSemaphore.availablePermits()).isEqualTo(4);
            assertThat(pricingPool.getQueue()).isEmpty();
        } finally {
            callers.shutdownNow();
            pricingPool.shutdownNow();
        }
    }
}
