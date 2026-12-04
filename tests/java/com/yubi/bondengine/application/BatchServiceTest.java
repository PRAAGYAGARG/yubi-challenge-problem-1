package com.yubi.bondengine.application;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.yubi.bondengine.adapter.out.memory.InMemoryEventBus;
import com.yubi.bondengine.adapter.out.memory.InMemoryTraceRepository;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleMode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BatchServiceTest {

    @Test
    void enforcesSizeSaturationTimeoutMixedErrorsAndCacheConsistency() {
        RequestNormaliser normaliser = new RequestNormaliser(null, NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        PricingService pricingService = new PricingService(
                normaliser,
                CalendarRegistry.defaultRegistry(),
                Caffeine.newBuilder().maximumSize(50_000).build(),
                new DualSolverOracle(),
                new InMemoryTraceRepository(),
                new InMemoryEventBus(),
                new InMemoryEventBus(),
                new SimpleMeterRegistry(),
                true);
        ExecutorService executor = new ThreadPoolExecutor(
                2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128));
        Semaphore sem = new Semaphore(1);
        try {
            BatchPricingService batchService = new BatchPricingService(
                    normaliser, pricingService, executor, sem, 100, 10, Duration.ofSeconds(10));

            RequestNormaliser.RawTermSheet rawTs = new RequestNormaliser.RawTermSheet(
                    "B-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                    LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                    Frequency.SEMI_ANNUAL, List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                    DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS", false, StubRule.NONE, List.of(),
                    BigDecimal.valueOf(100), CouponRounding.NONE);
            RequestNormaliser.RawPricingInput validItem = new RequestNormaliser.RawPricingInput(
                    rawTs, LocalDate.of(2020, 1, 15), 2, PricingMode.YIELD,
                    new BigDecimal("0.05"), null, null, null, null, null, null, null, null, false, true);
            RequestNormaliser.RawPricingInput invalidItem = new RequestNormaliser.RawPricingInput(
                    rawTs, LocalDate.of(2019, 1, 15), 2, PricingMode.YIELD,
                    new BigDecimal("0.05"), null, null, null, null, null, null, null, null, false, true);

            // First call misses schedule cache; second hits cache; outputs must be byte-identical
            PricingService.PricedResult uncached = pricingService.price(validItem);
            PricingService.PricedResult cached = pricingService.price(validItem);
            assertThat(uncached.cacheHit()).isFalse();
            assertThat(cached.cacheHit()).isTrue();
            assertThat(cached.trace().traceCanonical()).isEqualTo(uncached.trace().traceCanonical());

            // Mixed valid + invalid batch preserves order
            BatchPricingService.BatchOutcome mixed = batchService.priceBatch(List.of(validItem, invalidItem, validItem));
            assertThat(mixed.count()).isEqualTo(3);
            assertThat(mixed.succeeded()).isEqualTo(2);
            assertThat(mixed.failed()).isEqualTo(1);
            assertThat(mixed.results().get(1).error().code()).isEqualTo(ErrorCode.SETTLEMENT_BEFORE_ISSUE);

            // Empty -> 422 VALIDATION_ERROR; > maxBatchSize -> 413 BATCH_TOO_LARGE
            assertThatThrownBy(() -> batchService.priceBatch(List.of()))
                    .isInstanceOf(DomainException.class)
                    .extracting(ex -> ((DomainException) ex).code())
                    .isEqualTo(ErrorCode.VALIDATION_ERROR);
            List<RequestNormaliser.RawPricingInput> tooBig = Collections.nCopies(101, validItem);
            assertThatThrownBy(() -> batchService.priceBatch(tooBig))
                    .isInstanceOf(DomainException.class)
                    .extracting(ex -> ((DomainException) ex).code())
                    .isEqualTo(ErrorCode.BATCH_TOO_LARGE);

            // Saturated semaphore -> 429 TOO_MANY_REQUESTS
            sem.acquire();
            try {
                assertThatThrownBy(() -> batchService.priceBatch(List.of(validItem)))
                        .isInstanceOf(DomainException.class)
                        .extracting(ex -> ((DomainException) ex).code())
                        .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
            } finally {
                sem.release();
            }

            // Timeout -> 503 TIMEOUT
            BatchPricingService tinyTimeout = new BatchPricingService(
                    normaliser, pricingService,
                    java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(() -> {
                            try {
                                Thread.sleep(200);
                            } catch (InterruptedException ignored) {
                            }
                            r.run();
                        });
                        t.setDaemon(true);
                        return t;
                    }),
                    new Semaphore(2), 100, 1, Duration.ofMillis(10));
            assertThatThrownBy(() -> tinyTimeout.priceBatch(List.of(validItem)))
                    .isInstanceOf(DomainException.class)
                    .extracting(ex -> ((DomainException) ex).code())
                    .isEqualTo(ErrorCode.TIMEOUT);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            executor.shutdownNow();
        }
    }
}
