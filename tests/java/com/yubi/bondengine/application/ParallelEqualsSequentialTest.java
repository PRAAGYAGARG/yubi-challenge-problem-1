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
import com.yubi.bondengine.domain.trace.Sha256;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves parallel batch execution produces byte-identical hashes to sequential execution (INV-02).
 */
class ParallelEqualsSequentialTest {

    @Test
    void parallelBatchEqualsSequentialForFiveThousandMixedRequests() {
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
                false);
        ExecutorService executor = new ThreadPoolExecutor(
                Math.max(2, Runtime.getRuntime().availableProcessors()),
                Math.max(2, Runtime.getRuntime().availableProcessors()),
                0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1024));
        try {
            BatchPricingService batchService = new BatchPricingService(
                    normaliser, pricingService, executor, new Semaphore(4), 10_000, 64, Duration.ofSeconds(30));

            List<PricingRequest> requests = buildMixedRequests(5_000);
            StringBuilder seqConcat = new StringBuilder(5_000 * 64);
            List<String> seqHashes = new ArrayList<>(5_000);
            for (int i = 0; i < requests.size(); i++) {
                String outHash = pricingService.priceNormalised(requests.get(i)).trace().outputHash();
                seqHashes.add(outHash);
                seqConcat.append(i).append(':').append(outHash).append('\n');
            }
            String expectedBatchHash = Sha256.hex(seqConcat.toString());

            BatchPricingService.BatchOutcome batchOutcome = batchService.priceNormalisedBatch(requests);
            assertThat(batchOutcome.count()).isEqualTo(5_000);
            assertThat(batchOutcome.succeeded()).isEqualTo(5_000);
            assertThat(batchOutcome.failed()).isZero();
            assertThat(batchOutcome.batchHash()).isEqualTo(expectedBatchHash);
            for (int i = 0; i < 5_000; i++) {
                assertThat(batchOutcome.results().get(i).priced().trace().outputHash())
                        .isEqualTo(seqHashes.get(i));
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void parallelBatchHashIncludesIndexAndErrorCodeForFailedItemsDeterministically() {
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
                false);
        ExecutorService executor = new ThreadPoolExecutor(
                2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128));
        try {
            BatchPricingService batchService = new BatchPricingService(
                    normaliser, pricingService, executor, new Semaphore(4), 10_000, 1, Duration.ofSeconds(30));

            RequestNormaliser.RawTermSheet invalidTs = new RequestNormaliser.RawTermSheet(
                    "FAIL-FIXED-AMORT", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                    LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                    Frequency.ANNUAL,
                    List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                    DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS", false, StubRule.NONE,
                    List.of(new com.yubi.bondengine.domain.model.AmortStep(
                            LocalDate.of(2021, 1, 15), new BigDecimal("0.4"))),
                    BigDecimal.valueOf(100), CouponRounding.NONE);
            RequestNormaliser.RawPricingInput failInput = new RequestNormaliser.RawPricingInput(
                    invalidTs, LocalDate.of(2020, 1, 15), 1, com.yubi.bondengine.domain.model.PricingMode.YIELD,
                    new BigDecimal("0.05"), null, null, null, null, null, null, null, null, false, false);

            RequestNormaliser.RawTermSheet validTs = new RequestNormaliser.RawTermSheet(
                    "OK-FIXED", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                    LocalDate.of(2020, 1, 15), LocalDate.of(2023, 1, 15),
                    Frequency.ANNUAL,
                    List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                    DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS", false, StubRule.NONE, List.of(),
                    BigDecimal.valueOf(100), CouponRounding.NONE);
            RequestNormaliser.RawPricingInput okInput = new RequestNormaliser.RawPricingInput(
                    validTs, LocalDate.of(2020, 1, 15), 1, com.yubi.bondengine.domain.model.PricingMode.YIELD,
                    new BigDecimal("0.05"), null, null, null, null, null, null, null, null, false, false);

            // All-failed batch
            BatchPricingService.BatchOutcome allFailed = batchService.priceBatch(List.of(failInput, failInput));
            assertThat(allFailed.succeeded()).isZero();
            assertThat(allFailed.failed()).isEqualTo(2);
            assertThat(allFailed.batchHash()).isEqualTo(Sha256.hex("0:ERR:VALIDATION_ERROR\n1:ERR:VALIDATION_ERROR\n"));

            // Mixed batch
            String okHash = pricingService.price(okInput).trace().outputHash();
            BatchPricingService.BatchOutcome mixed = batchService.priceBatch(List.of(okInput, failInput));
            assertThat(mixed.succeeded()).isEqualTo(1);
            assertThat(mixed.failed()).isEqualTo(1);
            assertThat(mixed.batchHash()).isEqualTo(Sha256.hex("0:" + okHash + "\n1:ERR:VALIDATION_ERROR\n"));
        } finally {
            executor.shutdownNow();
        }
    }

    private static List<PricingRequest> buildMixedRequests(int count) {
        SplittableRandom rng = new SplittableRandom(20261204L);
        Frequency[] freqs = Frequency.values();
        DayCountConvention[] dcs = DayCountConvention.values();
        List<PricingRequest> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Frequency freq = freqs[i % freqs.length];
            DayCountConvention dc = dcs[i % dcs.length];
            LocalDate issue = LocalDate.of(2018 + (i % 6), 1, 15);
            LocalDate maturity = issue.plusYears(3 + (i % 10));
            BigDecimal rate = BigDecimal.valueOf(3 + rng.nextInt(8), 2);
            TermSheet ts = new TermSheet(
                    "MIX-" + (i % 200),
                    InstrumentType.FIXED,
                    "USD",
                    BigDecimal.valueOf(100),
                    issue,
                    maturity,
                    freq,
                    List.of(new RateStep(issue, rate)),
                    dc,
                    BusinessDayConvention.UNADJUSTED,
                    "WEEKENDS",
                    false,
                    StubRule.NONE,
                    List.of(),
                    BigDecimal.valueOf(100),
                    CouponRounding.NONE);
            LocalDate settle = issue.plusDays(rng.nextInt(400));
            if (i % 5 == 0) {
                list.add(PricingRequest.forCleanPrice(
                        ts, settle, freq, BigDecimal.valueOf(96 + rng.nextInt(8)),
                        NumericPolicy.DEFAULT, OracleMode.ALWAYS));
            } else {
                BigDecimal y = BigDecimal.valueOf(2 + rng.nextInt(10), 2);
                list.add(PricingRequest.forYield(ts, settle, freq, y, NumericPolicy.DEFAULT));
            }
        }
        return list;
    }
}
