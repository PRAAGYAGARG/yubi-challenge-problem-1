package com.yubi.bondengine.adapter.in.cli;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.RequestNormaliser;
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
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.pricing.ExactKernel;
import com.yubi.bondengine.domain.pricing.FastKernel;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.schedule.TermSheetHasher;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.trace.Sha256;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Deterministic throughput & latency microbenchmark suite B1-B8 per Section 16.1 and 16.2.
 */
public final class BenchmarkRunner {

    private BenchmarkRunner() {
    }

    public static BenchmarkSuite run(
            List<PricingRequest> samplePool,
            CalendarRegistry calendars,
            boolean fullBenchBudget) {
        int warmupRounds = fullBenchBudget ? 8 : 3;
        int warmupOps = fullBenchBudget ? 2_500 : 250;
        int measureRounds = fullBenchBudget ? 8 : 4;
        int measureOps = fullBenchBudget ? 10_000 : 300;

        // Canonical 20-flow semi-annual fixed bond (G1 template, 2008-02-15 -> 2017-11-15)
        TermSheet bond20 = new TermSheet(
                "BENCH-20FLOW", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        LocalDate settle20 = LocalDate.of(2008, 2, 15);
        Schedule cachedSched20 = ScheduleGenerator.generate(bond20, calendars);
        String calHash20 = calendars.get(bond20.calendarId()).versionHash();
        String schedKey20 = TermSheetHasher.hash(bond20, calHash20);
        Cache<String, Schedule> benchCache = Caffeine.newBuilder().maximumSize(50_000).build();
        benchCache.put(schedKey20, cachedSched20);

        PricingRequest b1ExactYield = PricingRequest.forYield(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT.withTier(Tier.EXACT));
        PricingRequest b2FastYield = PricingRequest.forYield(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                new BigDecimal("0.065"), NumericPolicy.DEFAULT.withTier(Tier.FAST));

        Remaining rem20 = Remaining.compute(
                bond20, cachedSched20, settle20, Frequency.SEMI_ANNUAL, NumericPolicy.DEFAULT.mathContext());
        BigDecimal exactRaw = ExactKernel.INSTANCE.evaluate(
                rem20,
                b1ExactYield.yield(),
                NumericPolicy.DEFAULT.mathContext()).dirtyValue();
        double fastRaw = FastKernel.INSTANCE.evaluate(
                rem20,
                b2FastYield.yield(),
                NumericPolicy.DEFAULT.mathContext()).dirtyValue().doubleValue();
        double maxExactFastDiff = exactRaw.subtract(BigDecimal.valueOf(fastRaw)).abs().doubleValue();

        BigDecimal exactClean = PricingEngine.price(b1ExactYield, cachedSched20).result().cleanPrice();
        PricingRequest b4Off = PricingRequest.forCleanPrice(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                exactClean, NumericPolicy.DEFAULT.withTier(Tier.EXACT), OracleMode.OFF);
        PricingRequest b4Sampled = PricingRequest.forCleanPrice(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                exactClean, NumericPolicy.DEFAULT.withTier(Tier.EXACT), OracleMode.SAMPLED);
        PricingRequest b4Always = PricingRequest.forCleanPrice(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                exactClean, NumericPolicy.DEFAULT.withTier(Tier.EXACT), OracleMode.ALWAYS);
        String[] sampledHashes = new String[256];
        for (int i = 0; i < 256; i++) {
            sampledHashes[i] = String.format(Locale.ROOT, "%02x000000", i);
        }

        // B7: 11-point curve on 20-flow bond
        ZeroCurve curve11 = new ZeroCurve("BENCH-INR-11", "INR", List.of(
                new CurvePoint(new BigDecimal("0.25"), new BigDecimal("0.0630")),
                new CurvePoint(new BigDecimal("0.5"), new BigDecimal("0.0645")),
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.0660")),
                new CurvePoint(new BigDecimal("2"), new BigDecimal("0.0675")),
                new CurvePoint(new BigDecimal("3"), new BigDecimal("0.0688")),
                new CurvePoint(new BigDecimal("5"), new BigDecimal("0.0705")),
                new CurvePoint(new BigDecimal("7"), new BigDecimal("0.0718")),
                new CurvePoint(new BigDecimal("10"), new BigDecimal("0.0730")),
                new CurvePoint(new BigDecimal("15"), new BigDecimal("0.0740")),
                new CurvePoint(new BigDecimal("20"), new BigDecimal("0.0746")),
                new CurvePoint(new BigDecimal("30"), new BigDecimal("0.0750"))));
        PricingRequest b7CurveReq = PricingRequest.forCurve(
                bond20, settle20, Frequency.SEMI_ANNUAL,
                curve11, 1L, "bench-curve-11", new BigDecimal("25"), NumericPolicy.DEFAULT);

        // B8: Monthly 30-year bond (360 flows), EXACT
        TermSheet bond360 = new TermSheet(
                "BENCH-360FLOW", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2050, 1, 15),
                Frequency.MONTHLY,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.06"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule sched360 = ScheduleGenerator.generate(bond360, calendars);
        PricingRequest b8Monthly30y = PricingRequest.forYield(
                bond360, LocalDate.of(2020, 1, 15), Frequency.MONTHLY,
                new BigDecimal("0.055"), NumericPolicy.DEFAULT.withTier(Tier.EXACT));

        // Pre-warm C2 JIT across all kernels, schedule generation, oracle, and trace hashing before measuring B1..B8
        int preWarmCount = fullBenchBudget ? 8_000 : 2_000;
        long warmSink = 0L;
        for (int i = 0; i < preWarmCount; i++) {
            warmSink ^= PricingEngine.price(b1ExactYield, cachedSched20).result().cleanPrice().unscaledValue().intValue();
            warmSink ^= PricingEngine.price(b2FastYield, cachedSched20).result().cleanPrice().unscaledValue().intValue();
            warmSink ^= ScheduleGenerator.generate(bond20, calendars.get(bond20.calendarId())).periods().size();
            warmSink ^= PricingEngine.price(b7CurveReq, cachedSched20).result().dirtyPrice().unscaledValue().intValue();
            if ((i & 7) == 0) {
                warmSink ^= PricingEngine.price(b4Always, cachedSched20, new DualSolverOracle(), null)
                        .result().yield().unscaledValue().intValue();
                warmSink ^= TraceBuilder.build(b1ExactYield, PricingEngine.price(b1ExactYield, cachedSched20))
                        .outputHash().hashCode();
                warmSink ^= PricingEngine.price(b8Monthly30y, sched360).result().dirtyPrice().unscaledValue().intValue();
            }
        }
        if (warmSink == Long.MIN_VALUE) {
            throw new IllegalStateException("Impossible sink");
        }

        List<BenchmarkEntry> entries = new ArrayList<>(8);

        // B1: Price from yield, EXACT, 20-flow, schedule cached
        BenchmarkEntry b1 = measureOp("B1", "Yield price, EXACT, 20-flow, schedule cached",
                warmupRounds, warmupOps, measureRounds, measureOps,
                i -> {
                    Schedule s = benchCache.getIfPresent(schedKey20);
                    return PricingEngine.price(b1ExactYield, s).result().cleanPrice().unscaledValue().intValue();
                }, Map.of());
        entries.add(b1);

        // B2: Price from yield, FAST, plus measured max abs(EXACT - FAST)
        entries.add(measureOp("B2", String.format(Locale.ROOT,
                        "Yield price, FAST, 20-flow (max diff = %.2e)", maxExactFastDiff),
                warmupRounds, warmupOps, measureRounds, measureOps,
                i -> PricingEngine.price(b2FastYield, benchCache.getIfPresent(schedKey20))
                        .result().cleanPrice().unscaledValue().intValue(),
                Map.of("maxExactFastDiff", maxExactFastDiff)));

        // B3: Price from yield, EXACT, schedule cache disabled (vs B1 cached)
        BenchmarkEntry b3 = measureOp("B3", "Yield price, EXACT, 20-flow, schedule cache disabled",
                warmupRounds, Math.max(200, warmupOps / 2), measureRounds, Math.max(400, measureOps / 2),
                i -> {
                    Schedule s = ScheduleGenerator.generate(bond20, calendars.get(bond20.calendarId()));
                    return PricingEngine.price(b1ExactYield, s).result().cleanPrice().unscaledValue().intValue();
                },
                Map.of("cachedB1P50Micros", b1.p50Micros()));
        entries.add(b3);

        // B4: Yield from price, oracle OFF vs SAMPLED(0.1) vs ALWAYS
        int solverWarmup = Math.max(100, warmupOps / 10);
        int solverMeasure = Math.max(200, measureOps / 10);
        DualSolverOracle benchOracle = new DualSolverOracle();
        BenchmarkEntry b4OffRes = measureOp("B4-OFF", "Yield solve (oracle OFF)",
                warmupRounds, solverWarmup, measureRounds, solverMeasure,
                i -> PricingEngine.price(b4Off, cachedSched20, benchOracle, null)
                        .result().yield().unscaledValue().intValue(),
                Map.of());
        BenchmarkEntry b4SampledRes = measureOp("B4-SAMPLED", "Yield solve (oracle SAMPLED 10%)",
                warmupRounds, solverWarmup, measureRounds, solverMeasure,
                i -> PricingEngine.price(b4Sampled, cachedSched20, benchOracle, sampledHashes[i & 255])
                        .result().yield().unscaledValue().intValue(),
                Map.of());
        BenchmarkEntry b4AlwaysRes = measureOp("B4-ALWAYS", "Yield solve (oracle ALWAYS)",
                warmupRounds, solverWarmup, measureRounds, solverMeasure,
                i -> PricingEngine.price(b4Always, cachedSched20, benchOracle, null)
                        .result().yield().unscaledValue().intValue(),
                Map.of());
        double oracleOverheadRatio = b4OffRes.p50Micros() > 0.0
                ? b4AlwaysRes.p50Micros() / b4OffRes.p50Micros() : 0.0;
        Map<String, Object> b4Details = new LinkedHashMap<>();
        b4Details.put("offP50Micros", round2(b4OffRes.p50Micros()));
        b4Details.put("offThroughputOpsPerSec", round2(b4OffRes.throughputOpsPerSec()));
        b4Details.put("sampledP50Micros", round2(b4SampledRes.p50Micros()));
        b4Details.put("sampledThroughputOpsPerSec", round2(b4SampledRes.throughputOpsPerSec()));
        b4Details.put("alwaysP50Micros", round2(b4AlwaysRes.p50Micros()));
        b4Details.put("alwaysThroughputOpsPerSec", round2(b4AlwaysRes.throughputOpsPerSec()));
        b4Details.put("alwaysVsOffRatio", round2(oracleOverheadRatio));
        entries.add(new BenchmarkEntry(
                "B4",
                String.format(Locale.ROOT,
                        "Yield solve oracle OFF=%.1fus / SAMPLED=%.1fus / ALWAYS=%.1fus",
                        b4OffRes.p50Micros(), b4SampledRes.p50Micros(), b4AlwaysRes.p50Micros()),
                b4AlwaysRes.operations(),
                b4AlwaysRes.p50Micros(),
                b4AlwaysRes.p95Micros(),
                b4AlwaysRes.p99Micros(),
                b4AlwaysRes.maxMicros(),
                b4AlwaysRes.meanMicros(),
                b4AlwaysRes.throughputOpsPerSec(),
                b4AlwaysRes.throughputStdDevOpsPerSec(),
                b4AlwaysRes.cvPercent(),
                b4AlwaysRes.cvUnstable(),
                b4AlwaysRes.heapUsedMb(),
                b4AlwaysRes.gcPauses(),
                b4AlwaysRes.gcPauseMs(),
                b4Details));

        // B5: Trace build + SHA-256 hashing overhead (includeTrace true vs false)
        int traceWarmup = Math.max(150, warmupOps / 4);
        int traceMeasure = Math.max(300, measureOps / 4);
        BenchmarkEntry b5NoTrace = measureOp("B5-NOTRACE", "Price without trace build",
                warmupRounds, traceWarmup, measureRounds, traceMeasure,
                i -> PricingEngine.price(b1ExactYield, cachedSched20).result().cleanPrice().unscaledValue().intValue(),
                Map.of());
        BenchmarkEntry b5WithTrace = measureOp("B5-TRACE", "Price + trace build + SHA-256",
                warmupRounds, traceWarmup, measureRounds, traceMeasure,
                i -> {
                    PricingEngine.PricingOutcome out = PricingEngine.price(b1ExactYield, cachedSched20);
                    return TraceBuilder.build(b1ExactYield, out).outputHash().hashCode();
                },
                Map.of());
        double traceOverheadUs = Math.max(0.0, b5WithTrace.p50Micros() - b5NoTrace.p50Micros());
        Map<String, Object> b5Details = new LinkedHashMap<>();
        b5Details.put("withoutTraceP50Micros", round2(b5NoTrace.p50Micros()));
        b5Details.put("withTraceP50Micros", round2(b5WithTrace.p50Micros()));
        b5Details.put("traceOverheadMicros", round2(traceOverheadUs));
        b5Details.put("withoutTraceThroughputOpsPerSec", round2(b5NoTrace.throughputOpsPerSec()));
        b5Details.put("withTraceThroughputOpsPerSec", round2(b5WithTrace.throughputOpsPerSec()));
        entries.add(new BenchmarkEntry(
                "B5",
                String.format(Locale.ROOT,
                        "Trace build + SHA-256 overhead (off=%.1fus, on=%.1fus, +%.1fus)",
                        b5NoTrace.p50Micros(), b5WithTrace.p50Micros(), traceOverheadUs),
                b5WithTrace.operations(),
                b5WithTrace.p50Micros(),
                b5WithTrace.p95Micros(),
                b5WithTrace.p99Micros(),
                b5WithTrace.maxMicros(),
                b5WithTrace.meanMicros(),
                b5WithTrace.throughputOpsPerSec(),
                b5WithTrace.throughputStdDevOpsPerSec(),
                b5WithTrace.cvPercent(),
                b5WithTrace.cvUnstable(),
                b5WithTrace.heapUsedMb(),
                b5WithTrace.gcPauses(),
                b5WithTrace.gcPauseMs(),
                b5Details));

        // B6: Mixed batch across threads {1, 2, 4, availableProcessors}
        int batchCount = fullBenchBudget ? 100_000 : 1_000;
        List<PricingRequest> mixedBatch = RandomPortfolio.enrichForThroughputMix(samplePool, batchCount, 20261204L);
        entries.add(measureBatchScaling("B6", batchCount, mixedBatch, calendars, benchCache, fullBenchBudget));

        // B7: Curve pricing, 20 flows, 11-point curve
        entries.add(measureOp("B7", "Curve pricing, 20-flow, 11-point curve",
                warmupRounds, warmupOps / 2, measureRounds, Math.max(400, measureOps / 2),
                i -> PricingEngine.price(b7CurveReq, cachedSched20).result().dirtyPrice().unscaledValue().intValue(),
                Map.of("curvePoints", 11, "flows", 20)));

        // B8: Monthly 30-year bond (360 flows), EXACT
        entries.add(measureOp("B8", "Monthly 30-year bond (360 flows), EXACT",
                warmupRounds, Math.max(100, warmupOps / 8), measureRounds, Math.max(200, measureOps / 8),
                i -> PricingEngine.price(b8Monthly30y, sched360).result().dirtyPrice().unscaledValue().intValue(),
                Map.of("flows", 360)));

        return new BenchmarkSuite(entries, fullBenchBudget ? "full" : "eval-reduced", captureEnvironment());
    }

    @FunctionalInterface
    private interface IntOp {
        int run(int idx);
    }

    private static BenchmarkEntry measureOp(
            String id,
            String description,
            int warmupRounds,
            int warmupOps,
            int measureRounds,
            int measureOps,
            IntOp op,
            Map<String, Object> details) {
        long blackhole = 0L;
        for (int r = 0; r < warmupRounds; r++) {
            for (int i = 0; i < warmupOps; i++) {
                blackhole ^= op.run(i);
            }
        }

        long gcCountBefore = totalGcCount();
        long gcTimeBefore = totalGcTimeMs();
        long[] latenciesNanos = new long[measureRounds * measureOps];
        double[] roundThroughputs = new double[measureRounds];
        int cursor = 0;
        long totalStart = System.nanoTime();
        for (int r = 0; r < measureRounds; r++) {
            long roundStart = System.nanoTime();
            for (int i = 0; i < measureOps; i++) {
                long t0 = System.nanoTime();
                blackhole ^= op.run(cursor);
                latenciesNanos[cursor++] = System.nanoTime() - t0;
            }
            long roundNanos = Math.max(1L, System.nanoTime() - roundStart);
            roundThroughputs[r] = (measureOps * 1_000_000_000.0) / roundNanos;
        }
        long totalElapsedNanos = Math.max(1L, System.nanoTime() - totalStart);
        long gcPauseMs = Math.max(0L, totalGcTimeMs() - gcTimeBefore);
        long gcPauses = Math.max(0L, totalGcCount() - gcCountBefore);

        Arrays.sort(latenciesNanos);
        double p50 = latenciesNanos[(int) (0.50 * (latenciesNanos.length - 1))] / 1_000.0;
        double p95 = latenciesNanos[(int) (0.95 * (latenciesNanos.length - 1))] / 1_000.0;
        double p99 = latenciesNanos[(int) (0.99 * (latenciesNanos.length - 1))] / 1_000.0;
        double max = latenciesNanos[latenciesNanos.length - 1] / 1_000.0;
        long sumNanos = 0L;
        for (long v : latenciesNanos) {
            sumNanos += v;
        }
        double mean = (sumNanos / (double) latenciesNanos.length) / 1_000.0;
        double overallOpsPerSec = (latenciesNanos.length * 1_000_000_000.0) / totalElapsedNanos;
        double stdDev = stdDev(roundThroughputs, mean(roundThroughputs));
        double cvPct = overallOpsPerSec > 0.0 ? (stdDev / overallOpsPerSec) * 100.0 : 0.0;

        if (blackhole == Long.MIN_VALUE) {
            throw new IllegalStateException("Impossible sink " + Sha256.hex("0"));
        }
        return new BenchmarkEntry(
                id, description, latenciesNanos.length,
                p50, p95, p99, max, mean,
                overallOpsPerSec, stdDev, cvPct, cvPct > 10.0,
                usedHeapMb(), gcPauses, gcPauseMs, details);
    }

    private static BenchmarkEntry measureBatchScaling(
            String id,
            int batchCount,
            List<PricingRequest> mixedBatch,
            CalendarRegistry calendars,
            Cache<String, Schedule> sharedCache,
            boolean fullBenchBudget) {
        int procs = Runtime.getRuntime().availableProcessors();
        TreeSet<Integer> threadCounts = new TreeSet<>(List.of(1, 2, 4, procs));
        // Warm cache once across all distinct instruments
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        RequestNormaliser normaliser = new RequestNormaliser(null, NumericPolicy.DEFAULT, OracleMode.OFF);
        PricingService benchPricing = new PricingService(
                normaliser, calendars, sharedCache, new DualSolverOracle(),
                null, null, null, meters, false);
        for (PricingRequest req : mixedBatch) {
            benchPricing.getOrBuildSchedule(req.termSheet());
        }

        int warmupRounds = fullBenchBudget ? 1 : 1;
        int measureRounds = fullBenchBudget ? 3 : 2;
        int chunkBatchSize = Math.min(10_000, batchCount);
        int chunksPerPass = Math.max(1, batchCount / chunkBatchSize);
        List<PricingRequest> chunkTemplate = mixedBatch.subList(0, chunkBatchSize);

        List<Map<String, Object>> scaling = new ArrayList<>();
        double seqTotalMs = -1.0;
        BenchmarkEntry bestEntry = null;

        long gcCountBefore = totalGcCount();
        long gcTimeBefore = totalGcTimeMs();

        for (int threads : threadCounts) {
            ExecutorService pool = new ThreadPoolExecutor(
                    threads, threads, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(1024),
                    new ThreadPoolExecutor.AbortPolicy());
            try {
                BatchPricingService batchSvc = new BatchPricingService(
                        normaliser, benchPricing, pool, new Semaphore(4),
                        10_000, 256, Duration.ofSeconds(120));
                for (int w = 0; w < warmupRounds; w++) {
                    batchSvc.priceNormalisedBatch(chunkTemplate);
                }
                long[] roundNanos = new long[measureRounds];
                double[] roundOps = new double[measureRounds];
                for (int r = 0; r < measureRounds; r++) {
                    long t0 = System.nanoTime();
                    for (int c = 0; c < chunksPerPass; c++) {
                        int from = (c * chunkBatchSize) % mixedBatch.size();
                        int to = Math.min(mixedBatch.size(), from + chunkBatchSize);
                        BatchPricingService.BatchOutcome out = batchSvc.priceNormalisedBatch(mixedBatch.subList(from, to));
                        if (out.failed() > 0) {
                            throw new IllegalStateException("Batch scaling benchmark had failures: " + out.failed());
                        }
                    }
                    long elapsed = Math.max(1L, System.nanoTime() - t0);
                    roundNanos[r] = elapsed;
                    roundOps[r] = (batchCount * 1_000_000_000.0) / elapsed;
                }
                Arrays.sort(roundNanos);
                double p50Us = roundNanos[(int) (0.50 * (roundNanos.length - 1))] / 1_000.0;
                double p95Us = roundNanos[(int) (0.95 * (roundNanos.length - 1))] / 1_000.0;
                double p99Us = roundNanos[(int) (0.99 * (roundNanos.length - 1))] / 1_000.0;
                double maxUs = roundNanos[roundNanos.length - 1] / 1_000.0;
                double meanMs = mean(roundNanos) / 1_000_000.0;
                if (threads == 1) {
                    seqTotalMs = meanMs;
                }
                double speedup = seqTotalMs > 0.0 ? seqTotalMs / meanMs : 1.0;
                double efficiency = speedup / threads;
                double opsMean = mean(roundOps);
                double opsStd = stdDev(roundOps, opsMean);
                double cv = opsMean > 0.0 ? (opsStd / opsMean) * 100.0 : 0.0;

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("threads", threads);
                row.put("batchSize", batchCount);
                row.put("meanMs", round2(meanMs));
                row.put("p50Ms", round2(p50Us / 1_000.0));
                row.put("throughputOpsPerSec", round2(opsMean));
                row.put("speedup", round2(speedup));
                row.put("efficiency", round2(efficiency));
                row.put("cvPercent", round2(cv));
                scaling.add(row);

                if (threads == procs || bestEntry == null) {
                    bestEntry = new BenchmarkEntry(
                            id,
                            String.format(Locale.ROOT,
                                    "Mixed batch (N=%d, threads=%d, speedup=%.2fx, eff=%.2f)",
                                    batchCount, threads, speedup, efficiency),
                            measureRounds * batchCount,
                            p50Us, p95Us, p99Us, maxUs, meanMs * 1_000.0,
                            opsMean, opsStd, cv, cv > 10.0,
                            usedHeapMb(),
                            Math.max(0L, totalGcCount() - gcCountBefore),
                            Math.max(0L, totalGcTimeMs() - gcTimeBefore),
                            new LinkedHashMap<>());
                }
            } finally {
                pool.shutdownNow();
            }
        }

        Map<String, Object> mergedDetails = new LinkedHashMap<>();
        mergedDetails.put("batchSize", batchCount);
        mergedDetails.put("fullSpecTarget", 100_000);
        mergedDetails.put("threadScaling", scaling);
        return new BenchmarkEntry(
                bestEntry.id(),
                bestEntry.description(),
                bestEntry.operations(),
                bestEntry.p50Micros(),
                bestEntry.p95Micros(),
                bestEntry.p99Micros(),
                bestEntry.maxMicros(),
                bestEntry.meanMicros(),
                bestEntry.throughputOpsPerSec(),
                bestEntry.throughputStdDevOpsPerSec(),
                bestEntry.cvPercent(),
                bestEntry.cvUnstable(),
                bestEntry.heapUsedMb(),
                bestEntry.gcPauses(),
                bestEntry.gcPauseMs(),
                mergedDetails);
    }

    public static BenchmarkEnvironment captureEnvironment() {
        String cpuModel = readCpuModel();
        int logicalCores = Runtime.getRuntime().availableProcessors();
        String jvmName = System.getProperty("java.vm.name", "unknown");
        String jvmVersion = System.getProperty("java.runtime.version", System.getProperty("java.version", "unknown"));
        List<String> jvmFlags = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(f -> f.startsWith("-XX") || f.startsWith("-Xm"))
                .toList();
        String cgroupCpu = readFirstLineIfPresent("/sys/fs/cgroup/cpu.max");
        String cgroupMem = readFirstLineIfPresent("/sys/fs/cgroup/memory.max");
        long maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
        String os = System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ")";
        return new BenchmarkEnvironment(
                EngineVersion.ENGINE_NUMERIC_VERSION,
                cpuModel,
                logicalCores,
                jvmName,
                jvmVersion,
                jvmFlags,
                cgroupCpu,
                cgroupMem,
                maxHeapMb,
                os);
    }

    private static String readCpuModel() {
        try {
            Path cpuInfo = Path.of("/proc/cpuinfo");
            if (Files.isReadable(cpuInfo)) {
                for (String line : Files.readAllLines(cpuInfo)) {
                    if (line.startsWith("model name") && line.contains(":")) {
                        return line.substring(line.indexOf(':') + 1).trim();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to system properties
        }
        String winCpu = System.getenv("PROCESSOR_IDENTIFIER");
        return (winCpu != null && !winCpu.isBlank()) ? winCpu : System.getProperty("os.arch", "unknown");
    }

    private static String readFirstLineIfPresent(String pathStr) {
        try {
            Path p = Path.of(pathStr);
            if (Files.isReadable(p)) {
                String content = Files.readString(p).trim();
                if (!content.isBlank()) {
                    return content;
                }
            }
        } catch (Exception ignored) {
            // Unavailable outside Linux container
        }
        return "unbounded";
    }

    private static double mean(double[] arr) {
        double sum = 0.0;
        for (double v : arr) {
            sum += v;
        }
        return arr.length == 0 ? 0.0 : sum / arr.length;
    }

    private static double mean(long[] arr) {
        double sum = 0.0;
        for (long v : arr) {
            sum += v;
        }
        return arr.length == 0 ? 0.0 : sum / arr.length;
    }

    private static double stdDev(double[] arr, double mean) {
        if (arr.length <= 1) {
            return 0.0;
        }
        double sumSq = 0.0;
        for (double v : arr) {
            double d = v - mean;
            sumSq += d * d;
        }
        return Math.sqrt(sumSq / (arr.length - 1));
    }

    private static double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private static double usedHeapMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);
    }

    private static long totalGcCount() {
        long sum = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = bean.getCollectionCount();
            if (c > 0) {
                sum += c;
            }
        }
        return sum;
    }

    private static long totalGcTimeMs() {
        long sum = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = bean.getCollectionTime();
            if (t > 0) {
                sum += t;
            }
        }
        return sum;
    }

    public record BenchmarkEnvironment(
            String engineVersion,
            String cpuModel,
            int logicalCores,
            String jvmName,
            String jvmVersion,
            List<String> jvmFlags,
            String containerCpuLimit,
            String containerMemoryLimit,
            long maxHeapMb,
            String os) {
    }

    public record BenchmarkEntry(
            String id,
            String description,
            int operations,
            double p50Micros,
            double p95Micros,
            double p99Micros,
            double maxMicros,
            double meanMicros,
            double throughputOpsPerSec,
            double throughputStdDevOpsPerSec,
            double cvPercent,
            boolean cvUnstable,
            double heapUsedMb,
            long gcPauses,
            long gcPauseMs,
            Map<String, Object> details) {
    }

    public record BenchmarkSuite(
            List<BenchmarkEntry> entries,
            String budgetMode,
            BenchmarkEnvironment environment) {
    }
}
