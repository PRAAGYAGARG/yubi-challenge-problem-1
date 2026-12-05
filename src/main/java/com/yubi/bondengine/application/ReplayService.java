package com.yubi.bondengine.application;

import com.yubi.bondengine.application.port.out.ReplayAuditRepository;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.trace.CanonicalJsonParser;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Executes deterministic trace replay by stored {@code inputHash} or supplied trace JSON.
 */
public class ReplayService {

    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");

    private final TraceRepository traceRepository;
    private final ReplayAuditRepository replayAuditRepository;
    private final CalendarRegistry calendarRegistry;
    private final MeterRegistry meterRegistry;

    public ReplayService(
            TraceRepository traceRepository,
            ReplayAuditRepository replayAuditRepository,
            CalendarRegistry calendarRegistry,
            MeterRegistry meterRegistry) {
        this.traceRepository = traceRepository;
        this.replayAuditRepository = replayAuditRepository;
        this.calendarRegistry = Objects.requireNonNull(calendarRegistry, "calendarRegistry");
        this.meterRegistry = meterRegistry;
    }

    public ReplayVerifier.ReplayResult replayByHash(String inputHash) {
        validateInputHash(inputHash);
        if (traceRepository == null) {
            throw new DomainException(ErrorCode.DEPENDENCY_UNAVAILABLE, "Trace repository is unavailable");
        }
        TraceRepository.StoredTrace stored;
        try {
            stored = traceRepository.findByInputHash(inputHash)
                    .orElseThrow(() -> new DomainException(
                            ErrorCode.TRACE_NOT_FOUND,
                            "Trace not found"));
        } catch (DomainException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new DomainException(
                    ErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Trace repository unavailable: " + ex.getMessage());
        }

        ReplayVerifier.ReplayResult result = ReplayVerifier.verifyStored(
                stored.inputHash(),
                stored.engineVersion(),
                stored.requestCanonical(),
                stored.outputHash(),
                stored.traceCanonical(),
                calendarRegistry);
        recordOutcome(inputHash, result);
        return result;
    }

    public ReplayVerifier.ReplayResult replayTraceJson(String traceJsonText) {
        if (traceJsonText == null || traceJsonText.isBlank()) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "trace JSON is required", "trace");
        }
        ReplayVerifier.ReplayResult result = ReplayVerifier.verifyTraceJson(traceJsonText, calendarRegistry);
        String inputHash = null;
        try {
            JsonValue parsed = CanonicalJsonParser.parse(traceJsonText);
            if (parsed instanceof JsonValue.JsonObject obj
                    && obj.get("inputHash") instanceof JsonValue.JsonString s) {
                inputHash = s.value();
            }
        } catch (RuntimeException ignored) {
            // Best-effort hash extraction for audit log
        }
        recordOutcome(inputHash, result);
        return result;
    }

    public TraceRepository.StoredTrace fetchTrace(String inputHash) {
        validateInputHash(inputHash);
        if (traceRepository == null) {
            throw new DomainException(ErrorCode.DEPENDENCY_UNAVAILABLE, "Trace repository is unavailable");
        }
        try {
            return traceRepository.findByInputHash(inputHash)
                    .orElseThrow(() -> new DomainException(
                            ErrorCode.TRACE_NOT_FOUND,
                            "Trace not found"));
        } catch (DomainException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new DomainException(
                    ErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Trace repository unavailable: " + ex.getMessage());
        }
    }

    public static void validateInputHash(String inputHash) {
        if (inputHash == null || !HEX_64.matcher(inputHash).matches()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "must be 64 lowercase hex characters",
                    "inputHash");
        }
    }

    private void recordOutcome(String inputHash, ReplayVerifier.ReplayResult result) {
        if (result.outcome() == ReplayOutcome.MISMATCH && meterRegistry != null) {
            Counter.builder("replay_mismatch_total").register(meterRegistry).increment();
        }
        if (inputHash != null && replayAuditRepository != null && traceRepository != null) {
            try {
                if (traceRepository.findByInputHash(inputHash).isPresent()) {
                    replayAuditRepository.save(inputHash, result);
                }
            } catch (RuntimeException ignored) {
                // Best-effort audit write
            }
        }
    }
}
