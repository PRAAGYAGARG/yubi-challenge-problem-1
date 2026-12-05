package com.yubi.bondengine.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.yubi.bondengine.application.port.out.OracleEventRepository;
import com.yubi.bondengine.application.port.out.ResultEventPublisher;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.calendar.HolidayCalendar;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.schedule.TermSheetHasher;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.solver.OracleVerdict;
import com.yubi.bondengine.domain.trace.PricingRequestCodec;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-request orchestration: normalise -> hash -> schedule cache -> compute -> trace -> persist -> publish.
 */
public class PricingService {

    private static final Logger log = LoggerFactory.getLogger(PricingService.class);

    private final RequestNormaliser normaliser;
    private final CalendarRegistry calendarRegistry;
    private final Cache<String, Schedule> scheduleCache;
    private final DualSolverOracle oracle;
    private final TraceRepository traceRepository;
    private final OracleEventRepository oracleEventRepository;
    private final ResultEventPublisher resultEventPublisher;
    private final MeterRegistry meterRegistry;
    private final boolean persistTrace;

    public PricingService(
            RequestNormaliser normaliser,
            CalendarRegistry calendarRegistry,
            Cache<String, Schedule> scheduleCache,
            DualSolverOracle oracle,
            TraceRepository traceRepository,
            OracleEventRepository oracleEventRepository,
            ResultEventPublisher resultEventPublisher,
            MeterRegistry meterRegistry,
            boolean persistTrace) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.calendarRegistry = Objects.requireNonNull(calendarRegistry, "calendarRegistry");
        this.scheduleCache = Objects.requireNonNull(scheduleCache, "scheduleCache");
        this.oracle = Objects.requireNonNull(oracle, "oracle");
        this.traceRepository = traceRepository;
        this.oracleEventRepository = oracleEventRepository;
        this.resultEventPublisher = resultEventPublisher;
        this.meterRegistry = meterRegistry;
        this.persistTrace = persistTrace;
    }

    public Schedule generateSchedule(RequestNormaliser.RawTermSheet rawTermSheet) {
        TermSheet ts = normaliser.normaliseTermSheet(rawTermSheet);
        return getOrBuildSchedule(ts).schedule();
    }

    public PricedResult price(RequestNormaliser.RawPricingInput rawInput) {
        PricingRequest request = normaliser.normalise(rawInput);
        return priceNormalised(request);
    }

    public PricedResult priceNormalised(PricingRequest request) {
        long startNanos = System.nanoTime();
        String inputHash = PricingRequestCodec.inputHash(request);
        ScheduleLookup lookup = getOrBuildSchedule(request.termSheet());
        long tEngineStart = System.nanoTime();
        PricingEngine.PricingOutcome outcome = PricingEngine.price(
                request, lookup.schedule(), oracle, inputHash);
        long engineNanos = Math.max(0L, System.nanoTime() - tEngineStart);
        PricingTrace trace = TraceBuilder.build(request, outcome);
        long tComputeEnd = System.nanoTime();
        long computeMicros = Math.max(0L, (tComputeEnd - startNanos) / 1_000L);

        recordOracleMetrics(outcome.oracleResult(), engineNanos);
        logOracleAlert(trace.inputHash(), request.termSheet().instrumentId(), outcome.oracleResult());
        long tPersistStart = System.nanoTime();
        boolean tracePersisted = persistTraceAndOracleEvent(trace, outcome.oracleResult());
        publishBestEffort(request, trace, outcome);
        long tEnd = System.nanoTime();
        long persistMicros = Math.max(0L, (tEnd - tPersistStart) / 1_000L);
        long totalMicros = Math.max(0L, (tEnd - startNanos) / 1_000L);

        Boolean illConditioned = outcome.oracleResult() == null ? null : outcome.oracleResult().illConditioned();
        java.math.BigDecimal residualRaw = outcome.oracleResult() == null
                ? null
                : outcome.oracleResult().residualRaw();
        java.math.BigDecimal yieldGapRaw = outcome.oracleResult() == null
                || outcome.oracleResult().brent() == null
                || !outcome.oracleResult().newton().converged()
                || !outcome.oracleResult().brent().converged()
                ? null
                : outcome.oracleResult().newton().root()
                        .subtract(outcome.oracleResult().brent().root(), request.numericPolicy().mathContext())
                        .abs()
                        .setScale(20, request.numericPolicy().rounding());
        return new PricedResult(
                request,
                outcome,
                trace,
                computeMicros,
                persistMicros,
                totalMicros,
                tracePersisted,
                lookup.cacheHit(),
                illConditioned,
                residualRaw,
                yieldGapRaw);
    }

    public ScheduleLookup getOrBuildSchedule(TermSheet ts) {
        HolidayCalendar calendar = calendarRegistry.get(ts.calendarId());
        String key = TermSheetHasher.hash(ts, calendar.versionHash());
        Schedule cached = scheduleCache.getIfPresent(key);
        if (cached != null) {
            return new ScheduleLookup(cached, true);
        }
        Schedule generated = ScheduleGenerator.generate(ts, calendar);
        scheduleCache.put(key, generated);
        return new ScheduleLookup(generated, false);
    }

    private void recordOracleMetrics(OracleResult oracleResult, long engineNanos) {
        if (oracleResult == null || meterRegistry == null) {
            return;
        }
        Counter.builder("oracle_runs_total").register(meterRegistry).increment();
        Counter.builder("oracle_verdict_total")
                .tag("verdict", oracleResult.verdict().name())
                .register(meterRegistry)
                .increment();
        int newtonIters = Math.max(1, oracleResult.newton().iterations());
        DistributionSummary.builder("solver_iterations")
                .tag("solver", "newton")
                .register(meterRegistry)
                .record(oracleResult.newton().iterations());
        if (oracleResult.brent() != null) {
            int brentIters = Math.max(1, oracleResult.brent().iterations());
            long totalIters = (long) newtonIters + brentIters;
            long newtonNanos = (engineNanos * newtonIters) / totalIters;
            long brentNanos = Math.max(0L, engineNanos - newtonNanos);
            Timer.builder("solver_seconds")
                    .tag("solver", "newton")
                    .register(meterRegistry)
                    .record(newtonNanos, TimeUnit.NANOSECONDS);
            DistributionSummary.builder("solver_iterations")
                    .tag("solver", "brent")
                    .register(meterRegistry)
                    .record(oracleResult.brent().iterations());
            Timer.builder("solver_seconds")
                    .tag("solver", "brent")
                    .register(meterRegistry)
                    .record(brentNanos, TimeUnit.NANOSECONDS);
        } else {
            Timer.builder("solver_seconds")
                    .tag("solver", "newton")
                    .register(meterRegistry)
                    .record(engineNanos, TimeUnit.NANOSECONDS);
        }
    }

    private void logOracleAlert(String inputHash, String instrumentId, OracleResult oracleResult) {
        if (oracleResult == null) {
            return;
        }
        if (oracleResult.verdict() == OracleVerdict.DIVERGED) {
            log.error("Dual-solver oracle DIVERGED inputHash={} instrumentId={} yieldGap={}",
                    inputHash, instrumentId, oracleResult.yieldGap());
        } else if (oracleResult.verdict() == OracleVerdict.NEWTON_FAILED_BRENT_USED) {
            log.warn("Dual-solver primary Newton failed; Brent fallback used inputHash={} instrumentId={}",
                    inputHash, instrumentId);
        }
    }

    private boolean persistTraceAndOracleEvent(PricingTrace trace, OracleResult oracleResult) {
        if (!persistTrace || traceRepository == null) {
            return false;
        }
        try {
            traceRepository.saveIfAbsent(trace);
            if (oracleResult != null
                    && oracleEventRepository != null
                    && (oracleResult.verdict() == OracleVerdict.DIVERGED
                    || oracleResult.verdict() == OracleVerdict.NEWTON_FAILED_BRENT_USED)) {
                oracleEventRepository.save(trace.inputHash(), oracleResult);
            }
            return true;
        } catch (RuntimeException ex) {
            if (meterRegistry != null) {
                Counter.builder("trace_persist_failed_total").register(meterRegistry).increment();
            }
            return false;
        }
    }

    private void publishBestEffort(
            PricingRequest request, PricingTrace trace, PricingEngine.PricingOutcome outcome) {
        if (resultEventPublisher == null) {
            return;
        }
        try {
            resultEventPublisher.publish(request, trace, outcome);
        } catch (RuntimeException ex) {
            if (meterRegistry != null) {
                Counter.builder("results_publish_failed_total").register(meterRegistry).increment();
            }
        }
    }

    public record ScheduleLookup(Schedule schedule, boolean cacheHit) {
    }

    public record PricedResult(
            PricingRequest request,
            PricingEngine.PricingOutcome outcome,
            PricingTrace trace,
            long computeMicros,
            long persistMicros,
            long totalMicros,
            boolean tracePersisted,
            boolean cacheHit,
            Boolean illConditioned,
            java.math.BigDecimal residualRaw,
            java.math.BigDecimal yieldGapRaw) {
    }
}
