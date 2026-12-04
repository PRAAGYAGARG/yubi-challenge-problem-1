package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.model.EngineVersion;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.DualSolverOracle;

/**
 * Pure domain deterministic replay verifier (Section 7.6, Figure 5).
 */
public final class ReplayVerifier {

    private static final DualSolverOracle DEFAULT_ORACLE = new DualSolverOracle();

    private ReplayVerifier() {
    }

    public static ReplayResult verifyStored(
            String storedInputHash,
            String storedEngineVersion,
            String requestCanonical,
            String storedOutputHash,
            String storedTraceCanonical,
            CalendarRegistry calendars) {
        if (storedInputHash == null || requestCanonical == null) {
            return new ReplayResult(
                    ReplayOutcome.STORED_RECORD_CORRUPT,
                    storedOutputHash,
                    null,
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    "$");
        }
        String computedInputHash = Sha256.hex(requestCanonical);
        if (!computedInputHash.equals(storedInputHash)) {
            return new ReplayResult(
                    ReplayOutcome.STORED_RECORD_CORRUPT,
                    storedOutputHash,
                    null,
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    "$.inputHash");
        }

        PricingRequestCodec.DecodedEnvelope envelope;
        try {
            JsonValue parsed = CanonicalJsonParser.parse(requestCanonical);
            envelope = PricingRequestCodec.decodeEnvelope(parsed);
        } catch (RuntimeException ex) {
            return new ReplayResult(
                    ReplayOutcome.STORED_RECORD_CORRUPT,
                    storedOutputHash,
                    null,
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    "$.normalisedRequest");
        }

        Schedule schedule = ScheduleGenerator.generate(envelope.request().termSheet(), calendars);
        PricingEngine.PricingOutcome pricingOutcome = PricingEngine.price(
                envelope.request(), schedule, DEFAULT_ORACLE, computedInputHash);
        PricingTrace recomputed = TraceBuilder.build(envelope.request(), pricingOutcome);

        String storedTraceHash = storedTraceCanonical != null ? Sha256.hex(storedTraceCanonical) : null;
        boolean outputMatches = recomputed.outputHash().equals(storedOutputHash);
        boolean traceMatches = storedTraceHash == null || recomputed.traceHash().equals(storedTraceHash);

        if (!outputMatches || !traceMatches) {
            String diffPath = "$.outputHash";
            if (storedTraceCanonical != null) {
                try {
                    JsonValue storedTraceTree = CanonicalJsonParser.parse(storedTraceCanonical);
                    String treeDiff = JsonDiff.firstDiffPath(storedTraceTree, recomputed.traceJson());
                    if (treeDiff != null) {
                        diffPath = treeDiff;
                    }
                } catch (RuntimeException ignored) {
                    diffPath = "$";
                }
            }
            return new ReplayResult(
                    ReplayOutcome.MISMATCH,
                    storedOutputHash,
                    recomputed.outputHash(),
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    diffPath);
        }

        if (!envelope.engineVersion().equals(EngineVersion.ENGINE_NUMERIC_VERSION)
                || (storedEngineVersion != null && !storedEngineVersion.equals(EngineVersion.ENGINE_NUMERIC_VERSION))) {
            return new ReplayResult(
                    ReplayOutcome.ENGINE_VERSION_MISMATCH,
                    storedOutputHash,
                    recomputed.outputHash(),
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    null);
        }

        return new ReplayResult(
                ReplayOutcome.MATCH,
                storedOutputHash,
                recomputed.outputHash(),
                EngineVersion.ENGINE_NUMERIC_VERSION,
                null);
    }

    public static ReplayResult verifyTraceJson(String traceJsonText, CalendarRegistry calendars) {
        JsonValue parsed = CanonicalJsonParser.parse(traceJsonText);
        if (!(parsed instanceof JsonValue.JsonObject obj)) {
            return new ReplayResult(
                    ReplayOutcome.STORED_RECORD_CORRUPT,
                    null,
                    null,
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    "$");
        }
        String inputHash = obj.get("inputHash") instanceof JsonValue.JsonString s ? s.value() : null;
        String engineVersion = obj.get("engineVersion") instanceof JsonValue.JsonString s ? s.value() : null;
        String outputHash = obj.get("outputHash") instanceof JsonValue.JsonString s ? s.value() : null;
        JsonValue numericPolicy = obj.get("numericPolicy");
        JsonValue request = obj.get("normalisedRequest");
        if (inputHash == null || engineVersion == null || outputHash == null
                || numericPolicy == null || request == null) {
            return new ReplayResult(
                    ReplayOutcome.STORED_RECORD_CORRUPT,
                    outputHash,
                    null,
                    EngineVersion.ENGINE_NUMERIC_VERSION,
                    "$");
        }
        String requestCanonical = CanonicalJson.write(JsonValue.objectBuilder()
                .putString("engineVersion", engineVersion)
                .put("numericPolicy", numericPolicy)
                .put("request", request)
                .build());
        JsonValue.ObjectBuilder withoutDiag = JsonValue.objectBuilder();
        obj.fields().forEach((k, v) -> {
            if (!"diagnostics".equals(k)) {
                withoutDiag.put(k, v);
            }
        });
        String traceCanonical = CanonicalJson.write(withoutDiag.build());
        return verifyStored(inputHash, engineVersion, requestCanonical, outputHash, traceCanonical, calendars);
    }

    public record ReplayResult(
            ReplayOutcome outcome,
            String expectedOutputHash,
            String actualOutputHash,
            String engineVersion,
            String firstDiffPath) {
    }
}
