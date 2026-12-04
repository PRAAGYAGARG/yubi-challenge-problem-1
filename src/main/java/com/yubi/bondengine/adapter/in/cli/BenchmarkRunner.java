package com.yubi.bondengine.adapter.in.cli;

import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.Sha256;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic throughput & latency microbenchmark suite B1-B8 (Section 15.6).
 */
public final class BenchmarkRunner {

    private BenchmarkRunner() {
    }

    public static BenchmarkSuite run(
            List<PricingRequest> samplePool,
            PricingService pricingService,
            BatchPricingService batchPricingService,
            ReplayService replayService,
            CalendarRegistry calendars,
            boolean fullBenchBudget) {
        int warmupRounds = fullBenchBudget ? 20 : 10;
        int warmupOps = fullBenchBudget ? 5_000 : 500;
        int measureRounds = fullBenchBudget ? 10 : 5;
        int measureOps = fullBenchBudget ? 20_000 : 1_000;

        PricingRequest base20Flow = pick20FlowOrFirst(samplePool);
        TermSheet ts = base20Flow.termSheet();
        Schedule sched = ScheduleGenerator.generate(ts, calendars);

        PricingRequest b1ExactYield = PricingRequest.forYield(
                ts, base20Flow.settlementDate(), base20Flow.compoundingFrequency(),
                base20Flow.yield(), NumericPolicy.DEFAULT.withTier(Tier.EXACT));
        PricingRequest b2FastYield = PricingRequest.forYield(
                ts, base20Flow.settlementDate(), base20Flow.compoundingFrequency(),
                base20Flow.yield(), NumericPolicy.DEFAULT.withTier(Tier.FAST));

        BigDecimal refClean = PricingEngine.price(b1ExactYield, sched).result().cleanPrice();

        PricingRequest b3ExactPriceOracle = PricingRequest.forCleanPrice(
                ts, base20Flow.settlementDate(), base20Flow.compoundingFrequency(),
                refClean, NumericPolicy.DEFAULT.withTier(Tier.EXACT), OracleMode.ALWAYS);
        PricingRequest b4FastPriceOff = PricingRequest.forCleanPrice(
                ts, base20Flow.settlementDate(), base20Flow.compoundingFrequency(),
                refClean, NumericPolicy.DEFAULT.withTier(Tier.FAST), OracleMode.OFF);
        PricingRequest b5FastPriceSampled = PricingRequest.forCleanPrice(
                ts, base20Flow.settlementDate(), base20Flow.compoundingFrequency(),
                refClean, NumericPolicy.DEFAULT.withTier(Tier.FAST), OracleMode.SAMPLED);

        ZeroCurve curve = new ZeroCurve("BENCH-INR", "INR", List.of(
                new CurvePoint(new BigDecimal("0.5"), new BigDecimal("0.065")),
                new CurvePoint(new BigDecimal("2"), new BigDecimal("0.068")),
                new CurvePoint(new BigDecimal("5"), new BigDecimal("0.071")),
                new CurvePoint(new BigDecimal("10"), new BigDecimal("0.073")),
                new CurvePoint(new BigDecimal("30"), new BigDecimal("0.075"))));
        PricingRequest b6Curve = PricingRequest.forCurve(
                ts, base20Flow.settlementDate(), Frequency.SEMI_ANNUAL,
                curve, 1L, "bench-hash", new BigDecimal("25"), NumericPolicy.DEFAULT);

        PricingTrace traceForReplay = TraceBuilder.build(
                b1ExactYield, PricingEngine.price(b1ExactYield, sched));
        String traceJsonForReplay = traceForReplay.traceCanonical();

        List<PricingRequest> batch1000 = new ArrayList<>(1_000);
        for (int i = 0; i < 1_000; i++) {
            batch1000.add(samplePool.get(i % samplePool.size()));
        }

        List<BenchmarkEntry> entries = new ArrayList<>(8);

        entries.add(measureOp("B1", "EXACT tier yield-mode 20-flow",
                warmupRounds, warmupOps, measureRounds, measureOps,
                i -> PricingEngine.price(b1ExactYield, sched).result().cleanPrice().unscaledValue().intValue()));

        entries.add(measureOp("B2", "FAST tier yield-mode 20-flow",
                warmupRounds, warmupOps, measureRounds, measureOps,
                i -> PricingEngine.price(b2FastYield, sched).result().cleanPrice().unscaledValue().intValue()));

        int solverMeasureOps = Math.max(200, measureOps / 10);
        entries.add(measureOp("B3", "EXACT tier price + oracle ALWAYS",
                warmupRounds, Math.max(100, warmupOps / 10), measureRounds, solverMeasureOps,
                i -> PricingEngine.price(b3ExactPriceOracle, sched).result().yield().unscaledValue().intValue()));

        entries.add(measureOp("B4", "FAST tier price + oracle OFF",
                warmupRounds, Math.max(100, warmupOps / 10), measureRounds, solverMeasureOps,
                i -> PricingEngine.price(b4FastPriceOff, sched).result().yield().unscaledValue().intValue()));

        String[] sampledHashes = new String[256];
        for (int i = 0; i < 256; i++) {
            sampledHashes[i] = String.format(Locale.ROOT, "%02x000000", i);
        }
        entries.add(measureOp("B5", "FAST tier price + oracle SAMPLED (10%)",
                warmupRounds, Math.max(100, warmupOps / 10), measureRounds, solverMeasureOps,
                i -> PricingEngine.price(b5FastPriceSampled, sched,
                        new com.yubi.bondengine.domain.solver.DualSolverOracle(),
                        sampledHashes[i & 255]).result().yield().unscaledValue().intValue()));

        entries.add(measureOp("B6", "CURVE interpolated 20-flow",
                warmupRounds, warmupOps, measureRounds, measureOps,
                i -> PricingEngine.price(b6Curve, sched).result().cleanPrice().unscaledValue().intValue()));

        int batchWarmup = fullBenchBudget ? 5 : 2;
        int batchMeasure = fullBenchBudget ? 10 : 3;
        entries.add(measureBatch("B7", "Batch parallel (N=1000)",
                batchWarmup, batchMeasure, batch1000, batchPricingService));

        int replayOps = Math.max(150, measureOps / 10);
        entries.add(measureOp("B8", "Replay single verification",
                warmupRounds, Math.max(80, warmupOps / 15), measureRounds, replayOps,
                i -> replayService.replayTraceJson(traceJsonForReplay).outcome().ordinal()));

        return new BenchmarkSuite(entries, fullBenchBudget ? "full" : "eval-reduced");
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
            IntOp op) {
        long blackhole = 0L;
        for (int r = 0; r < warmupRounds; r++) {
            for (int i = 0; i < warmupOps; i++) {
                blackhole ^= op.run(i);
            }
        }

        long gcCountBefore = totalGcCount();
        long gcTimeBefore = totalGcTimeMs();
        long[] latenciesNanos = new long[measureRounds * measureOps];
        int cursor = 0;
        long totalStart = System.nanoTime();
        for (int r = 0; r < measureRounds; r++) {
            for (int i = 0; i < measureOps; i++) {
                long t0 = System.nanoTime();
                blackhole ^= op.run(cursor);
                latenciesNanos[cursor++] = System.nanoTime() - t0;
            }
        }
        long totalElapsedNanos = Math.max(1L, System.nanoTime() - totalStart);
        long gcPauseMs = Math.max(0L, totalGcTimeMs() - gcTimeBefore);
        long gcPauses = Math.max(0L, totalGcCount() - gcCountBefore);

        Arrays.sort(latenciesNanos);
        double p50 = latenciesNanos[(int) (0.50 * (latenciesNanos.length - 1))] / 1_000.0;
        double p95 = latenciesNanos[(int) (0.95 * (latenciesNanos.length - 1))] / 1_000.0;
        double p99 = latenciesNanos[(int) (0.99 * (latenciesNanos.length - 1))] / 1_000.0;
        double opsPerSec = (latenciesNanos.length * 1_000_000_000.0) / totalElapsedNanos;
        double heapMb = usedHeapMb();

        if (blackhole == Long.MIN_VALUE) {
            throw new IllegalStateException("Impossible sink " + Sha256.hex("0"));
        }
        return new BenchmarkEntry(
                id, description, latenciesNanos.length, p50, p95, p99, opsPerSec, heapMb, gcPauses, gcPauseMs);
    }

    private static BenchmarkEntry measureBatch(
            String id,
            String description,
            int warmupBatches,
            int measureBatches,
            List<PricingRequest> batch,
            BatchPricingService batchService) {
        long blackhole = 0L;
        for (int r = 0; r < warmupBatches; r++) {
            blackhole ^= batchService.priceNormalisedBatch(batch).succeeded();
        }

        long gcCountBefore = totalGcCount();
        long gcTimeBefore = totalGcTimeMs();
        long[] latenciesNanos = new long[measureBatches];
        long totalStart = System.nanoTime();
        for (int r = 0; r < measureBatches; r++) {
            long t0 = System.nanoTime();
            blackhole ^= batchService.priceNormalisedBatch(batch).succeeded();
            latenciesNanos[r] = System.nanoTime() - t0;
        }
        long totalElapsedNanos = Math.max(1L, System.nanoTime() - totalStart);
        long gcPauseMs = Math.max(0L, totalGcTimeMs() - gcTimeBefore);
        long gcPauses = Math.max(0L, totalGcCount() - gcCountBefore);

        Arrays.sort(latenciesNanos);
        double p50 = latenciesNanos[(int) (0.50 * (latenciesNanos.length - 1))] / 1_000.0;
        double p95 = latenciesNanos[(int) (0.95 * (latenciesNanos.length - 1))] / 1_000.0;
        double p99 = latenciesNanos[(int) (0.99 * (latenciesNanos.length - 1))] / 1_000.0;
        long totalItems = (long) measureBatches * batch.size();
        double itemsPerSec = (totalItems * 1_000_000_000.0) / totalElapsedNanos;
        if (blackhole == Long.MIN_VALUE) {
            throw new IllegalStateException("Impossible");
        }
        return new BenchmarkEntry(
                id, description, (int) totalItems, p50, p95, p99, itemsPerSec, usedHeapMb(), gcPauses, gcPauseMs);
    }

    private static PricingRequest pick20FlowOrFirst(List<PricingRequest> pool) {
        for (PricingRequest r : pool) {
            if (r.termSheet().couponFrequency() == Frequency.SEMI_ANNUAL) {
                return r;
            }
        }
        return pool.get(0);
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

    public record BenchmarkEntry(
            String id,
            String description,
            int operations,
            double p50Micros,
            double p95Micros,
            double p99Micros,
            double throughputOpsPerSec,
            double heapUsedMb,
            long gcPauses,
            long gcPauseMs) {
    }

    public record BenchmarkSuite(List<BenchmarkEntry> entries, String budgetMode) {
    }
}
